package com.sellerdesk.notification;

import static com.sellerdesk.returns.ReturnTestApi.condition;
import static com.sellerdesk.returns.ReturnTestApi.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sellerdesk.cod.CodTestApi;
import com.sellerdesk.courier.provider.mock.MockCourierProvider;
import com.sellerdesk.inventory.InventoryTestApi;
import com.sellerdesk.notification.service.NotificationJobs;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.returns.ReturnTestApi;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;

/**
 * The notification jobs and listeners against a real MongoDB (docs/modules/NOTIFICATIONS.md §9).
 * Scheduling is off in tests; the job methods are called directly.
 */
class NotificationJobsIntegrationTest extends MongoIntegrationTestBase {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    @Autowired
    private NotificationJobs jobs;

    @Autowired
    private MockCourierProvider mockCourier;

    private TestOwner owner;
    private InventoryTestApi inventory;
    private OrderTestApi orders;

    @BeforeEach
    void setUp() throws Exception {
        mockCourier.reset();
        owner = createVerifiedOwner("notify");
        inventory = new InventoryTestApi(mockMvc);
        orders = new OrderTestApi(mockMvc);
    }

    // ==== Low stock ========================================================================

    @Test
    void lowStockAlertsOncePerEpisode() throws Exception {
        String variant = variant("NT-LOW");
        inventory.restockOk(owner.bearer(), variant, 5); // threshold 5 → LOW

        jobs.lowStockSweep();
        jobs.lowStockSweep();
        assertThat(notifications("LOW_STOCK")).hasSize(1);
        assertThat(notifications("LOW_STOCK").get(0).getString("title")).isEqualTo("Low stock: NT-LOW");

        // Restocked above the threshold: no alert while fine.
        inventory.restockOk(owner.bearer(), variant, 10);
        jobs.lowStockSweep();
        assertThat(notifications("LOW_STOCK")).hasSize(1);
        // Down again: a new episode, a new alert.
        inventory.adjust(owner.bearer(), variant, -12, "DAMAGED", null).andExpect(status().isCreated());
        jobs.lowStockSweep();
        assertThat(notifications("LOW_STOCK")).hasSize(2);
    }

    // ==== Stale pending ====================================================================

    @Test
    void aPendingOrderOlderThanTheShopsHoursAlertsOnce() throws Exception {
        String variant = variant("NT-STALE");
        inventory.restockOk(owner.bearer(), variant, 10);
        String old = orders.createOrder(owner.bearer(), variant, 1);
        String recent = orders.createOrder(owner.bearer(), variant, 1);
        setCreatedAt(old, Instant.now().minus(Duration.ofHours(25)));
        setCreatedAt(recent, Instant.now().minus(Duration.ofHours(23)));

        jobs.stalePendingSweep();
        jobs.stalePendingSweep();

        List<Document> stale = notifications("STALE_PENDING_ORDER");
        assertThat(stale).singleElement().satisfies(n -> {
            assertThat(n.getString("dedupeKey")).isEqualTo("STALE_PENDING:" + old);
            assertThat(n.get("link", Document.class).getString("id")).isEqualTo(old);
        });
    }

    @Test
    void oneBrokenShopDoesNotStopTheOthers() throws Exception {
        String variant = variant("NT-BRK");
        inventory.restockOk(owner.bearer(), variant, 10);
        String old = orders.createOrder(owner.bearer(), variant, 1);
        setCreatedAt(old, Instant.now().minus(Duration.ofHours(30)));
        // An active shop whose settings cannot be read: its run throws.
        mongoTemplate.insert(new Document("_id", new ObjectId("000000000000000000000abc")).append("status", "ACTIVE")
                .append("name", "Broken").append("settings", "not-a-document"), "shops");

        NotificationJobs.RunResult result = jobs.stalePendingSweep();

        assertThat(result.failedShops()).isOne();
        assertThat(result.shops()).isEqualTo(2);
        assertThat(notifications("STALE_PENDING_ORDER")).hasSize(1);
    }

    // ==== Daily summary and email ==========================================================

    @Test
    void dailySummaryCountsTheDhakaDayAndIsMadeOnce() throws Exception {
        String variant = variant("NT-DAY");
        inventory.restockOk(owner.bearer(), variant, 10);
        LocalDate yesterday = LocalDate.now(DHAKA).minusDays(1);
        String late = orders.createOrder(owner.bearer(), variant, 1);
        String early = orders.createOrder(owner.bearer(), variant, 1);
        setCreatedAt(late, yesterday.atTime(23, 30).atZone(DHAKA).toInstant());   // yesterday
        setCreatedAt(early, yesterday.plusDays(1).atTime(0, 30).atZone(DHAKA).toInstant()); // today

        jobs.dailySummary(yesterday);
        jobs.dailySummary(yesterday);

        assertThat(notifications("DAILY_SUMMARY")).singleElement().satisfies(n ->
                assertThat(n.getString("message")).startsWith("1 new order, 0 delivered"));
    }

    @Test
    void optedInOwnersGetTheEmailAndAMailFailureIsRecordedNotThrown() throws Exception {
        optIn();
        LocalDate day = LocalDate.now(DHAKA).minusDays(1);
        jobs.dailySummary(day);
        assertThat(awaitEmailStatus("DAILY_SUMMARY")).isEqualTo("SENT");
        assertThat(sentTo(owner.email(), "Daily summary")).isTrue();

        // The next day the mail server is down.
        Mockito.clearInvocations(mailSender);
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(SimpleMailMessage.class));
        NotificationJobs.RunResult result = jobs.dailySummary(day.minusDays(1));
        assertThat(result.failedShops()).isZero();
        assertThat(result.created()).isOne();
        assertThat(awaitEmailStatusOf("DAILY:" + day.minusDays(1))).isEqualTo("FAILED");
        // Running again sends nothing a second time.
        Mockito.reset(mailSender);
        jobs.dailySummary(day);
        Thread.sleep(300);
        assertThat(sentTo(owner.email(), "Daily summary")).isFalse();
    }

    @Test
    void notOptedInMeansNoEmail() throws Exception {
        jobs.dailySummary(LocalDate.now(DHAKA).minusDays(1));
        Thread.sleep(300);
        assertThat(sentTo(owner.email(), "Daily summary")).isFalse();
        assertThat(notifications("DAILY_SUMMARY").get(0).containsKey("email")).isFalse();
    }

    // ==== Events ===========================================================================

    @Test
    void receivingAReturnNotifiesOnce() throws Exception {
        ReturnTestApi returns = new ReturnTestApi(mockMvc);
        String v = returns.variantWithStock(owner.bearer(), "NT-RET", 10);
        String orderId = returns.orderIn(owner.bearer(), "DELIVERED", line(v, 2));
        String returnId = returns.createOk(owner.bearer(), orderId, line(v, 2));

        returns.receive(owner.bearer(), returnId, condition(v, 1, 1)).andExpect(status().isOk());
        returns.receive(owner.bearer(), returnId, condition(v, 1, 1)).andExpect(status().isOk());

        assertThat(notifications("RETURN_RECEIVED")).singleElement().satisfies(n ->
                assertThat(n.getString("message")).isEqualTo("1 unit back on the shelf, 1 damaged."));
    }

    @Test
    void aNotificationFailureNeverBreaksTheReceive() throws Exception {
        ReturnTestApi returns = new ReturnTestApi(mockMvc);
        String v = returns.variantWithStock(owner.bearer(), "NT-RF", 10);
        String orderId = returns.orderIn(owner.bearer(), "DELIVERED", line(v, 1));
        String returnId = returns.createOk(owner.bearer(), orderId, line(v, 1));
        if (!mongoTemplate.collectionExists("notifications")) {
            mongoTemplate.createCollection("notifications");
        }
        mongoTemplate.executeCommand(new Document("collMod", "notifications")
                .append("validator", new Document("_id", new Document("$exists", false))));
        try {
            returns.receive(owner.bearer(), returnId, condition(v, 1, 0)).andExpect(status().isOk());
        } finally {
            mongoTemplate.executeCommand(new Document("collMod", "notifications").append("validator", new Document()));
        }
        assertThat(notifications("RETURN_RECEIVED")).isEmpty();
    }

    @Test
    void aSettlementPaymentLeavingADifferenceNotifies() throws Exception {
        CodTestApi cod = new CodTestApi(mockMvc);
        CodTestApi.Parcel parcel = cod.delivered(owner.bearer(), "NT-COD");
        String settlement = CodTestApi.id(cod.createOk(owner.bearer(), parcel.shipmentId()));

        cod.pay(owner.bearer(), settlement, parcel.expectedPayout() - 500).andExpect(status().isOk());
        cod.pay(owner.bearer(), settlement, 500).andExpect(status().isOk()); // exact now: no alert

        assertThat(notifications("SETTLEMENT_DIFFERENCE")).singleElement().satisfies(n ->
                assertThat(n.getString("title")).isEqualTo("STL-1: courier paid ৳5 less"));
    }

    // ---- helpers ------------------------------------------------------------------------

    private String variant(String sku) throws Exception {
        return ProductTestApi.variantId(new ProductTestApi(mockMvc).createOk(owner.bearer(), "Notify " + sku, sku), 0);
    }

    private void setCreatedAt(String orderId, Instant at) {
        mongoTemplate.updateFirst(new Query(Criteria.where("_id").is(new ObjectId(orderId))),
                new Update().set("createdAt", Date.from(at)).set("statusHistory.0.at", Date.from(at)), "orders");
    }

    private List<Document> notifications(String type) {
        return mongoTemplate.find(new Query(Criteria.where("type").is(type)
                .and("shopId").is(new ObjectId(owner.shopId()))), Document.class, "notifications");
    }

    private void optIn() {
        mongoTemplate.updateFirst(new Query(Criteria.where("_id").is(new ObjectId(owner.shopId()))),
                new Update().set("settings.emailNotifications", new Document("dailySummary", true)
                        .append("settlementDifference", true).append("lowStockDigest", true)), "shops");
    }

    private String awaitEmailStatus(String type) throws InterruptedException {
        return awaitEmail(Criteria.where("type").is(type));
    }

    private String awaitEmailStatusOf(String dedupeKey) throws InterruptedException {
        return awaitEmail(Criteria.where("dedupeKey").is(dedupeKey));
    }

    /** The email is sent on another thread: wait up to 5 s for its status. */
    private String awaitEmail(Criteria criteria) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            Document n = mongoTemplate.findOne(new Query(criteria), Document.class, "notifications");
            if (n != null && n.get("email", Document.class) != null) {
                return n.get("email", Document.class).getString("status");
            }
            Thread.sleep(50);
        }
        return null;
    }

    private boolean sentTo(String email, String subjectPart) {
        return Mockito.mockingDetails(mailSender).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("send") && i.getArguments().length == 1
                        && i.getArgument(0) instanceof SimpleMailMessage)
                .map(i -> (SimpleMailMessage) i.getArgument(0))
                .anyMatch(m -> m.getTo() != null && email.equals(m.getTo()[0]) && m.getSubject() != null
                        && m.getSubject().contains(subjectPart));
    }
}
