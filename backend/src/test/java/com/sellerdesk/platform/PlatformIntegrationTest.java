package com.sellerdesk.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.model.UserStatus;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.staff.StaffTestApi;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class PlatformIntegrationTest extends MongoIntegrationTestBase {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    record RouteSpec(String method, String pattern) {
    }

    static Stream<RouteSpec> allPlatformRoutes() {
        return Stream.of(
                new RouteSpec("GET", "/api/v1/platform/shops"),
                new RouteSpec("GET", "/api/v1/platform/shops/{shopId}"),
                new RouteSpec("POST", "/api/v1/platform/shops/{shopId}/suspend"),
                new RouteSpec("POST", "/api/v1/platform/shops/{shopId}/activate"),
                new RouteSpec("PUT", "/api/v1/platform/shops/{shopId}/plan"),
                new RouteSpec("GET", "/api/v1/platform/plan-requests"),
                new RouteSpec("POST", "/api/v1/platform/plan-requests/{id}/approve"),
                new RouteSpec("POST", "/api/v1/platform/plan-requests/{id}/reject"),
                new RouteSpec("GET", "/api/v1/platform/stats"),
                new RouteSpec("GET", "/api/v1/platform/audit-logs"));
    }

    private String createPlatformAdminBearer() {
        User admin = new User();
        admin.setEmail(uniqueEmail("plat-admin"));
        admin.setName("Platform Operator");
        admin.setPasswordHash("$2a$12$HASHED");
        admin.setRole(Role.PLATFORM_ADMIN);
        admin.setShopId(null);
        admin.setPermissions(Set.of());
        admin.setStatus(UserStatus.ACTIVE);
        admin.setTokenVersion(0);
        User saved = mongoTemplate.insert(admin);
        return "Bearer " + jwtService.generateAccessToken(saved.getId(), null, Role.PLATFORM_ADMIN, Set.of(), 0);
    }

    @Test
    void routeCoverageGuardEnsuresEveryPlatformMappingIsSecurityTested() {
        Set<String> actual = new TreeSet<>();
        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            Set<String> patterns = info.getPatternValues();
            for (String p : patterns) {
                if (p.startsWith("/api/v1/platform")) {
                    Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                    for (RequestMethod m : methods) {
                        actual.add(m.name() + " " + p);
                    }
                }
            }
        });
        Set<String> tested = allPlatformRoutes()
                .map(r -> r.method() + " " + r.pattern())
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        assertThat(actual).containsExactlyInAnyOrderElementsOf(tested);
    }

    @ParameterizedTest
    @MethodSource("allPlatformRoutes")
    void everyPlatformEndpointRejectsUnauthenticatedAndEveryShopRole(RouteSpec route) throws Exception {
        TestOwner owner = createVerifiedOwner("fence-" + route.method().toLowerCase());
        String dummyId = new ObjectId().toHexString();
        String url = route.pattern()
                .replace("{shopId}", owner.shopId())
                .replace("{id}", dummyId);

        mockMvc.perform(buildRequest(route.method(), url))
                .andExpect(status().isUnauthorized());

        List<String> shopBearers = List.of(
                owner.bearer(),
                bearerForStaff(owner.shopId(), Role.MODERATOR),
                bearerForStaff(owner.shopId(), Role.PACKER),
                bearerForStaff(owner.shopId(), Role.ACCOUNTANT));
        for (String bearer : shopBearers) {
            mockMvc.perform(buildRequest(route.method(), url).header("Authorization", bearer))
                    .andExpect(status().isForbidden());
        }
    }

    private MockHttpServletRequestBuilder buildRequest(String method, String url) {
        return switch (method) {
            case "GET" -> get(url);
            case "POST" -> post(url).contentType(JSON).content("{\"reason\":\"check\",\"note\":\"check\"}");
            case "PUT" -> put(url).contentType(JSON).content("{\"plan\":\"STARTER\",\"note\":\"check\"}");
            default -> throw new IllegalArgumentException(method);
        };
    }

    @Test
    void platformAdminGets403OnAllShopEndpoints() throws Exception {
        String adminBearer = createPlatformAdminBearer();
        for (String path : List.of("/api/v1/orders", "/api/v1/products", "/api/v1/shop",
                "/api/v1/subscription", "/api/v1/audit-logs", "/api/v1/expenses")) {
            mockMvc.perform(get(path).header("Authorization", adminBearer))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void suspendBlocksApiLoginRefreshResetAndInviteWhileOtherShopsUnaffected() throws Exception {
        TestOwner shopA = createVerifiedOwner("plat-susp-a");
        TestOwner shopB = createVerifiedOwner("plat-susp-b");
        String adminBearer = createPlatformAdminBearer();

        // Create a pending invite on shopA before suspending.
        StaffTestApi staffApi = new StaffTestApi(mockMvc, mailSender);
        String invitedEmail = uniqueEmail("susp-staff");
        staffApi.invite(shopA.bearer(), invitedEmail, "PACKER");
        String inviteToken = staffApi.awaitInviteToken(invitedEmail);

        // Issue an OTP for password reset for owner A.
        org.mockito.Mockito.clearInvocations(mailSender);
        mockMvc.perform(post("/api/v1/auth/password/forgot").contentType(JSON)
                .content("{\"email\":\"%s\"}".formatted(shopA.email())));
        String resetOtp = awaitEmailedCode(shopA.email());

        // Suspend shop A.
        mockMvc.perform(post("/api/v1/platform/shops/{shopId}/suspend", shopA.shopId())
                        .header("Authorization", adminBearer)
                        .contentType(JSON)
                        .content("{\"reason\":\"Chargeback investigation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.suspendReason").value("Chargeback investigation"));

        // Existing access token fails immediately with 401 SHOP_SUSPENDED.
        mockMvc.perform(get("/api/v1/orders").header("Authorization", shopA.bearer()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SHOP_SUSPENDED"));

        // Login with correct password -> 403 SHOP_SUSPENDED; wrong password -> 401 INVALID_CREDENTIALS.
        mockMvc.perform(post("/api/v1/auth/login").contentType(JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(shopA.email(), OWNER_PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SHOP_SUSPENDED"));
        mockMvc.perform(post("/api/v1/auth/login").contentType(JSON)
                        .content("{\"email\":\"%s\",\"password\":\"wrongPassword99\"}".formatted(shopA.email())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // Refresh fails with 401 SHOP_SUSPENDED and clears sd_refresh cookie.
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(shopA.refreshCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SHOP_SUSPENDED"))
                .andExpect(header().string("Set-Cookie", Matchers.containsString("sd_refresh=;")));

        mockMvc.perform(post("/api/v1/auth/password/reset").contentType(JSON)
                        .content("{\"email\":\"%s\",\"code\":\"%s\",\"newPassword\":\"newValidPass2026\"}"
                                .formatted(shopA.email(), resetOtp)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SHOP_SUSPENDED"));

        mockMvc.perform(post("/api/v1/auth/invitations/accept").contentType(JSON)
                        .content("{\"token\":\"%s\",\"name\":\"Staff\",\"password\":\"staffPass2026\"}"
                                .formatted(inviteToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SHOP_SUSPENDED"));

        // Shop B is completely unaffected.
        mockMvc.perform(get("/api/v1/orders").header("Authorization", shopB.bearer()))
                .andExpect(status().isOk());

        // Activate shop A -> old pre-suspension token still invalid (tokenVersion bumped), fresh login works.
        mockMvc.perform(post("/api/v1/platform/shops/{shopId}/activate", shopA.shopId())
                        .header("Authorization", adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(get("/api/v1/orders").header("Authorization", shopA.bearer()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        MvcResult loginOk = mockMvc.perform(post("/api/v1/auth/login").contentType(JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(shopA.email(), OWNER_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        String newBearer = "Bearer " + JsonPath.read(loginOk.getResponse().getContentAsString(), "$.accessToken");
        mockMvc.perform(get("/api/v1/orders").header("Authorization", newBearer))
                .andExpect(status().isOk());

        Thread.sleep(250);
        long platformAuditCount = mongoTemplate.count(
                new org.springframework.data.mongodb.core.query.Query(
                        org.springframework.data.mongodb.core.query.Criteria.where("scope").is("PLATFORM")
                                .and("shopId").is(new ObjectId(shopA.shopId()))),
                "audit_logs");
        assertThat(platformAuditCount).isGreaterThanOrEqualTo(2);
    }

    @Test
    void upgradeApprovalRejectionPlanOverrideDirectoryStatsAndAuditWorkWithoutLeakingSecrets() throws Exception {
        TestOwner shop1 = createVerifiedOwner("plat-dir-1");
        TestOwner shop2 = createVerifiedOwner("plat-dir-2");
        String adminBearer = createPlatformAdminBearer();

        // Create an order on shop1 so stats/list show activity.
        ProductTestApi products = new ProductTestApi(mockMvc);
        String v1 = ProductTestApi.variantId(products.createOk(shop1.bearer(), "Tee", "PLAT-TEE-1"), 0);
        new OrderTestApi(mockMvc).createOrder(shop1.bearer(), v1, 1);

        // Shop1 submits upgrade to STARTER -> admin approves -> shop1 moves to STARTER.
        MvcResult req1 = mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                        .header("Authorization", shop1.bearer())
                        .contentType(JSON)
                        .content("{\"requestId\":\"%s\",\"toPlan\":\"STARTER\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        String req1Id = JsonPath.read(req1.getResponse().getContentAsString(), "$.id");

        // Shop2 submits upgrade to PRO -> admin rejects.
        MvcResult req2 = mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                        .header("Authorization", shop2.bearer())
                        .contentType(JSON)
                        .content("{\"requestId\":\"%s\",\"toPlan\":\"PRO\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        String req2Id = JsonPath.read(req2.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/v1/platform/plan-requests").header("Authorization", adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(req1Id));

        mockMvc.perform(post("/api/v1/platform/plan-requests/{id}/approve", req1Id)
                        .header("Authorization", adminBearer)
                        .contentType(JSON).content("{\"note\":\"bKash verified\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/platform/plan-requests/{id}/approve", req1Id)
                        .header("Authorization", adminBearer)
                        .contentType(JSON).content("{\"note\":\"again\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_REQUEST_NOT_PENDING"));

        mockMvc.perform(get("/api/v1/subscription").header("Authorization", shop1.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("STARTER"))
                .andExpect(jsonPath("$.currentPeriodEnd").isNotEmpty());

        mockMvc.perform(post("/api/v1/platform/plan-requests/{id}/reject", req2Id)
                        .header("Authorization", adminBearer)
                        .contentType(JSON).content("{\"note\":\"Payment reference mismatch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.payment.status").value("REFUNDED"));

        // Direct plan override up to PRO.
        mockMvc.perform(put("/api/v1/platform/shops/{shopId}/plan", shop2.shopId())
                        .header("Authorization", adminBearer)
                        .contentType(JSON)
                        .content("{\"plan\":\"PRO\",\"periodDays\":45,\"note\":\"VIP partner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO"));

        // Directory, detail, stats, and audit logs never leak secrets.
        String shopsJson = mockMvc.perform(get("/api/v1/platform/shops").header("Authorization", adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(Matchers.greaterThanOrEqualTo(2)))
                .andReturn().getResponse().getContentAsString();
        assertThat(shopsJson).contains(shop1.shopId()).contains(shop2.shopId())
                .doesNotContain("passwordHash").doesNotContain("tokenVersion");

        String detailJson = mockMvc.perform(get("/api/v1/platform/shops/{shopId}", shop1.shopId())
                        .header("Authorization", adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("STARTER"))
                .andExpect(jsonPath("$.orderCount").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(detailJson).doesNotContain("passwordHash").doesNotContain("tokenVersion");

        mockMvc.perform(get("/api/v1/platform/stats").header("Authorization", adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shops.total").value(Matchers.greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.ordersToday").value(Matchers.greaterThanOrEqualTo(1)));

        Thread.sleep(250);
        mockMvc.perform(get("/api/v1/platform/audit-logs?scope=PLATFORM")
                        .header("Authorization", adminBearer)
                        .header("X-Forwarded-For", "198.51.100.12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(Matchers.greaterThanOrEqualTo(3)))
                .andExpect(jsonPath("$.content[0].ip").exists());
    }

    @Test
    void noPublicOrStaffPathCanCreatePlatformAdmin() throws Exception {
        String email = uniqueEmail("no-admin");
        mockMvc.perform(post("/api/v1/auth/register-shop").contentType(JSON)
                        .content("""
                                {"ownerName":"Sneaky","email":"%s","password":"ownerPass2026",
                                 "shopName":"Sneak Shop","shopPhone":"01712345678","role":"PLATFORM_ADMIN"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        Document ownerDoc = mongoTemplate.findOne(
                new org.springframework.data.mongodb.core.query.Query(
                        org.springframework.data.mongodb.core.query.Criteria.where("email").is(email)),
                Document.class, "users");
        assertThat(ownerDoc.getString("role")).isEqualTo("SHOP_OWNER");

        TestOwner owner = createVerifiedOwner("no-admin-staff");
        mockMvc.perform(post("/api/v1/staff/invitations").header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"email\":\"%s\",\"role\":\"PLATFORM_ADMIN\"}".formatted(uniqueEmail("p"))))
                .andExpect(status().isBadRequest());

        StaffTestApi staff = new StaffTestApi(mockMvc, mailSender);
        StaffTestApi.Member m = staff.inviteAndAccept(owner.bearer(), uniqueEmail("m-p"), "PACKER");
        mockMvc.perform(patch("/api/v1/staff/{id}", m.userId()).header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"role\":\"PLATFORM_ADMIN\"}"))
                .andExpect(status().isBadRequest());
    }
}
