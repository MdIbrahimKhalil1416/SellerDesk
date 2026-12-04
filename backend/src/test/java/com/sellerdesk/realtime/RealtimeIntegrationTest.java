package com.sellerdesk.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.model.UserStatus;
import com.sellerdesk.common.security.AppUserDetailsService;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.realtime.service.RealtimeSessionSweeper;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Real sockets against the running server (docs/modules/REALTIME.md §10): ticket, handshake,
 * auth, events after REST writes, shop isolation, revocation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealtimeIntegrationTest extends MongoIntegrationTestBase {

    private static final String ORIGIN = "http://localhost:5173";

    @LocalServerPort
    private int port;

    @Autowired
    private RealtimeSessionSweeper sweeper;

    @Autowired
    private AppUserDetailsService userDetailsService;

    private final StandardWebSocketClient client = new StandardWebSocketClient();
    private final List<Client> opened = new java.util.ArrayList<>();

    private TestOwner shopA;
    private TestOwner shopB;

    @BeforeEach
    void shops() throws Exception {
        shopA = createVerifiedOwner("rt-a");
        shopB = createVerifiedOwner("rt-b");
    }

    @AfterEach
    void closeAll() {
        for (Client c : opened) {
            try {
                if (c.session != null && c.session.isOpen()) {
                    c.session.close();
                }
            } catch (Exception ignored) {
                // closed already
            }
        }
    }

    /** Collects text frames and the close status of one client socket. */
    static final class Client extends TextWebSocketHandler {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
        WebSocketSession session;

        @Override
        protected void handleTextMessage(WebSocketSession s, TextMessage message) {
            messages.add(message.getPayload());
        }

        @Override
        public void afterConnectionClosed(WebSocketSession s, CloseStatus status) {
            closed.complete(status);
        }

        void send(String json) throws Exception {
            session.sendMessage(new TextMessage(json));
        }

        String next(Duration max) throws InterruptedException {
            return messages.poll(max.toMillis(), TimeUnit.MILLISECONDS);
        }

        CloseStatus awaitClose(Duration max) throws Exception {
            return closed.get(max.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    private String ticket(String bearer) throws Exception {
        String body = mockMvc.perform(post("/api/v1/realtime/ticket").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(body, "$.expiresInSeconds")).isEqualTo(30);
        return JsonPath.read(body, "$.ticket");
    }

    private Client open(String origin, String query) throws Exception {
        Client c = new Client();
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin(origin);
        c.session = client.execute(c, headers, URI.create("ws://localhost:" + port + "/ws/events" + query))
                .get(5, TimeUnit.SECONDS);
        opened.add(c);
        return c;
    }

    private Client connected(String bearer) throws Exception {
        Client c = open(ORIGIN, "");
        c.send("{\"type\":\"auth\",\"ticket\":\"" + ticket(bearer) + "\"}");
        assertThat(c.next(Duration.ofSeconds(3))).isEqualTo("{\"type\":\"ready\"}");
        return c;
    }

    private String createOrder(TestOwner owner, String sku) throws Exception {
        String variant = ProductTestApi.variantId(new ProductTestApi(mockMvc).createOk(owner.bearer(), "Item " + sku, sku), 0);
        return new OrderTestApi(mockMvc).createOrder(owner.bearer(), variant, 1);
    }

    @Test
    void orderCreatedThroughRestReachesTheSameShopWithin2Seconds() throws Exception {
        Client a = connected(shopA.bearer());

        String orderId = createOrder(shopA, "RT-A-1");

        String event = null;
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline) {
            String m = a.next(Duration.ofMillis(200));
            if (m != null && m.contains("ORDER_CHANGED")) {
                event = m;
                break;
            }
        }
        assertThat(event).contains("\"id\":\"" + orderId + "\"").doesNotContain(shopA.shopId());
        assertThat(event.length()).isLessThanOrEqualTo(200);
    }

    @Test
    void otherShopReceivesNothing() throws Exception {
        Client b = connected(shopB.bearer());
        createOrder(shopA, "RT-A-2");
        assertThat(b.next(Duration.ofSeconds(1))).isNull();
    }

    @Test
    void pingIsAnswered() throws Exception {
        Client a = connected(shopA.bearer());
        a.send("{\"type\":\"ping\"}");
        assertThat(a.next(Duration.ofSeconds(2))).isEqualTo("{\"type\":\"pong\"}");
    }

    @Test
    void reusedTicketIsClosed4401() throws Exception {
        String t = ticket(shopA.bearer());
        Client first = open(ORIGIN, "");
        first.send("{\"type\":\"auth\",\"ticket\":\"" + t + "\"}");
        assertThat(first.next(Duration.ofSeconds(3))).isEqualTo("{\"type\":\"ready\"}");

        Client second = open(ORIGIN, "");
        second.send("{\"type\":\"auth\",\"ticket\":\"" + t + "\"}");
        assertThat(second.awaitClose(Duration.ofSeconds(3)).getCode()).isEqualTo(4401);
    }

    @Test
    void jwtInQueryStringIsIgnoredAndNoAuthClosesAfterTimeout() throws Exception {
        Client c = open(ORIGIN, "?access_token=" + shopA.accessToken() + "&token=" + shopA.accessToken());
        assertThat(c.awaitClose(Duration.ofSeconds(8)).getCode()).isEqualTo(4401);
        assertThat(c.messages).isEmpty();
    }

    @Test
    void wrongOriginIsRejectedAtHandshake() {
        assertThatThrownBy(() -> open("https://evil.example.com", "")).isInstanceOf(Exception.class);
    }

    @Test
    void missingOriginIsRejectedAtHandshake() {
        assertThatThrownBy(() -> {
            Client c = new Client();
            client.execute(c, new WebSocketHttpHeaders(), URI.create("ws://localhost:" + port + "/ws/events"))
                    .get(5, TimeUnit.SECONDS);
        }).isInstanceOf(Exception.class);
    }

    @Test
    void revokedStaffIsClosedOnTheNextSweep() throws Exception {
        String staffBearer = bearerForStaff(shopA.shopId(), Role.MODERATOR);
        Client staff = connected(staffBearer);
        Client owner = connected(shopA.bearer());
        User u = mongoTemplate.findOne(Query.query(Criteria.where("shopId").is(shopA.shopId())
                .and("role").is(Role.MODERATOR)), User.class);

        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(u.getId())),
                new Update().set("status", UserStatus.DISABLED).inc("tokenVersion", 1), User.class);
        userDetailsService.evictFromCache(u.getId());
        sweeper.sweep();

        assertThat(staff.awaitClose(Duration.ofSeconds(3)).getCode()).isEqualTo(4401);
        assertThat(owner.session.isOpen()).isTrue();
    }

    @Test
    void suspendedShopIsClosed4403() throws Exception {
        Client a = connected(shopA.bearer());
        Client b = connected(shopB.bearer());
        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(shopA.shopId())),
                new Update().set("status", "SUSPENDED"), "shops");
        userDetailsService.evictShopStatus(shopA.shopId());
        sweeper.sweep();

        assertThat(a.awaitClose(Duration.ofSeconds(3)).getCode()).isEqualTo(4403);
        assertThat(b.session.isOpen()).isTrue();
    }

    @Test
    void platformAdminGetsNoTicket() throws Exception {
        User admin = new User();
        admin.setEmail(uniqueEmail("rt-admin"));
        admin.setName("Admin");
        admin.setRole(Role.PLATFORM_ADMIN);
        admin.setStatus(UserStatus.ACTIVE);
        admin.setTokenVersion(0);
        User saved = mongoTemplate.insert(admin);
        String bearer = "Bearer " + jwtService.generateAccessToken(saved.getId(), null, Role.PLATFORM_ADMIN, Set.of(), 0);

        mockMvc.perform(post("/api/v1/realtime/ticket").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    void ticketNeedsLogin() throws Exception {
        mockMvc.perform(post("/api/v1/realtime/ticket")).andExpect(status().isUnauthorized());
    }
}
