package com.sellerdesk.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.model.UserStatus;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.staff.StaffTestApi;
import com.sellerdesk.subscription.service.PlanLimitGuard;
import com.sellerdesk.subscription.service.SubscriptionJobs;
import com.sellerdesk.subscription.service.SubscriptionMigrations;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.time.Instant;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class SubscriptionIntegrationTest extends MongoIntegrationTestBase {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    @Autowired
    private PlanLimitGuard planLimitGuard;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private SubscriptionJobs subscriptionJobs;

    @Autowired
    private SubscriptionMigrations subscriptionMigrations;

    private void seedMonthlyOrders(String shopId, int ordersCreated) {
        String period = YearMonth.now(OrderRules.SHOP_ZONE).toString();
        mongoTemplate.remove(
                new Query(Criteria.where("shopId").is(new ObjectId(shopId)).and("period").is(period)),
                "subscription_usage");
        Document usage = new Document("shopId", new ObjectId(shopId))
                .append("period", period)
                .append("ordersCreated", ordersCreated)
                .append("expiresAt", Date.from(Instant.now().plus(400, ChronoUnit.DAYS)));
        mongoTemplate.insert(usage, "subscription_usage");
    }

    private void seedActiveProducts(String shopId, int count) {
        List<Document> batch = new ArrayList<>(count);
        ObjectId sid = new ObjectId(shopId);
        Date now = new Date();
        for (int i = 0; i < count; i++) {
            String sku = "SEED-" + shortTag() + "-" + i;
            Document variant = new Document("id", new ObjectId().toHexString())
                    .append("sku", sku)
                    .append("name", "Seed Variant " + i)
                    .append("price", 10_000L)
                    .append("status", "ACTIVE")
                    .append("stock", new Document("onHand", 10).append("reserved", 0));
            batch.add(new Document("shopId", sid)
                    .append("name", "Seed Product " + i)
                    .append("nameLower", "seed product " + i)
                    .append("status", "ACTIVE")
                    .append("variants", List.of(variant))
                    .append("minPrice", 10_000L)
                    .append("maxPrice", 10_000L)
                    .append("version", 0L)
                    .append("createdAt", now)
                    .append("updatedAt", now));
        }
        mongoTemplate.insert(batch, "products");
    }

    private static String shortTag() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    @Test
    void newShopGetsFreePlanAndOwnerEndpointsWorkAndEnforceRoles() throws Exception {
        TestOwner owner = createVerifiedOwner("sub-basic");

        mockMvc.perform(get("/api/v1/subscription").header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.limits.ORDERS_PER_MONTH").value(100))
                .andExpect(jsonPath("$.limits.ACTIVE_PRODUCTS").value(30))
                .andExpect(jsonPath("$.limits.STAFF_USERS").value(1))
                .andExpect(jsonPath("$.usage.ORDERS_PER_MONTH").value(0));

        mockMvc.perform(get("/api/v1/subscription/plans").header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        // Staff user can read subscription & plans, but gets 403 on owner upgrade endpoints.
        String staffBearer = bearerForStaff(owner.shopId(), Role.PACKER);
        mockMvc.perform(get("/api/v1/subscription").header("Authorization", staffBearer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/subscription/plans").header("Authorization", staffBearer)).andExpect(status().isOk());

        String reqId = UUID.randomUUID().toString();
        mockMvc.perform(post("/api/v1/subscription/upgrade-requests").header("Authorization", staffBearer)
                        .contentType(JSON)
                        .content("{\"requestId\":\"%s\",\"toPlan\":\"STARTER\"}".formatted(reqId)))
                .andExpect(status().isForbidden());

        // Platform admin token gets 403 on shop subscription endpoints.
        User admin = new User();
        admin.setEmail(uniqueEmail("sub-admin"));
        admin.setName("Platform Admin");
        admin.setPasswordHash("$2a$12$HASHED");
        admin.setRole(Role.PLATFORM_ADMIN);
        admin.setPermissions(Set.of());
        admin.setStatus(UserStatus.ACTIVE);
        admin.setTokenVersion(0);
        User savedAdmin = mongoTemplate.insert(admin);
        String adminBearer = "Bearer " + jwtService.generateAccessToken(
                savedAdmin.getId(), null, Role.PLATFORM_ADMIN, Set.of(), 0);
        mockMvc.perform(get("/api/v1/subscription").header("Authorization", adminBearer))
                .andExpect(status().isForbidden());

        // Owner submits upgrade request -> 201, replay -> 200, second pending -> 409, cancel -> CANCELLED.
        MvcResult created = mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                        .header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"requestId\":\"%s\",\"toPlan\":\"STARTER\"}".formatted(reqId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.amount").value(50000))
                .andExpect(jsonPath("$.payment.status").value("PAID"))
                .andReturn();
        String upgradeId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                        .header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"requestId\":\"%s\",\"toPlan\":\"STARTER\"}".formatted(reqId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(upgradeId));

        mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                        .header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"requestId\":\"%s\",\"toPlan\":\"PRO\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_REQUEST_PENDING"));

        mockMvc.perform(get("/api/v1/subscription/upgrade-requests").header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(upgradeId));

        mockMvc.perform(post("/api/v1/subscription/upgrade-requests/{id}/cancel", upgradeId)
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.status").value("REFUNDED"));

        mockMvc.perform(post("/api/v1/subscription/upgrade-requests/{id}/cancel", upgradeId)
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_REQUEST_NOT_PENDING"));
    }

    @Test
    void monthlyOrderLimitEnforcedAndRollbackDoesNotConsume() throws Exception {
        TestOwner owner = createVerifiedOwner("sub-orders");
        ProductTestApi products = new ProductTestApi(mockMvc);
        String variantId = ProductTestApi.variantId(
                products.createOk(owner.bearer(), "Shirt", "SHIRT-" + shortTag()), 0);
        seedMonthlyOrders(owner.shopId(), 98);

        // Two orders succeed (99, 100); 3rd fails with 402 PLAN_LIMIT_REACHED.
        OrderTestApi orders = new OrderTestApi(mockMvc);
        orders.createOrder(owner.bearer(), variantId, 1);
        orders.createOrder(owner.bearer(), variantId, 1);

        mockMvc.perform(post("/api/v1/orders").header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content(OrderTestApi.orderJson(OrderTestApi.line(variantId, 1))))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("PLAN_LIMIT_REACHED"))
                .andExpect(jsonPath("$.details.limitType").value("ORDERS_PER_MONTH"))
                .andExpect(jsonPath("$.details.limit").value(100))
                .andExpect(jsonPath("$.details.used").value(100))
                .andExpect(jsonPath("$.details.plan").value("FREE"));

        // Rolled-back transaction returns consumed slot.
        seedMonthlyOrders(owner.shopId(), 98);
        SystemActorScope.runAs(owner.shopId(), SystemActor.system(), () -> {
            assertThatThrownBy(() -> transactionRunner.run(() -> {
                planLimitGuard.consumeOrder();
                throw new IllegalStateException("simulated order failure");
            })).isInstanceOf(IllegalStateException.class);
            return null;
        });

        String period = YearMonth.now(OrderRules.SHOP_ZONE).toString();
        Document usage = mongoTemplate.findOne(
                new Query(Criteria.where("shopId").is(new ObjectId(owner.shopId())).and("period").is(period)),
                Document.class, "subscription_usage");
        assertThat(usage.getInteger("ordersCreated")).isEqualTo(98);
    }

    @Test
    void concurrentLastOrderSlotAllowsOnlyOneWinner() throws Exception {
        TestOwner owner = createVerifiedOwner("sub-race");
        ProductTestApi products = new ProductTestApi(mockMvc);
        String variantId = ProductTestApi.variantId(
                products.createOk(owner.bearer(), "Cap", "CAP-" + shortTag()), 0);
        seedMonthlyOrders(owner.shopId(), 99);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> task = () -> {
                ready.countDown();
                go.await();
                return mockMvc.perform(post("/api/v1/orders")
                                .header("Authorization", owner.bearer())
                                .contentType(JSON)
                                .content(OrderTestApi.orderJson(OrderTestApi.line(variantId, 1))))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> f1 = pool.submit(task);
            Future<Integer> f2 = pool.submit(task);
            ready.await();
            go.countDown();
            List<Integer> statuses = List.of(f1.get(), f2.get());
            assertThat(statuses).containsExactlyInAnyOrder(201, 402);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void activeProductAndStaffLimitsAndDowngradeReadWriteRulesWork() throws Exception {
        TestOwner owner = createVerifiedOwner("sub-prod-staff");
        seedActiveProducts(owner.shopId(), 29);

        ProductTestApi products = new ProductTestApi(mockMvc);
        String createdJson = products.createOk(owner.bearer(), "Thirtieth", "SKU30-" + shortTag());
        String p30Id = JsonPath.read(createdJson, "$.id");

        mockMvc.perform(post("/api/v1/products").header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content(ProductTestApi.productJson("Thirty-first", null, "SKU31-" + shortTag())))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("PLAN_LIMIT_REACHED"))
                .andExpect(jsonPath("$.details.limitType").value("ACTIVE_PRODUCTS"));

        // Downgrade rule: even with 35 products on FREE, existing read & edit still work, create is blocked.
        seedActiveProducts(owner.shopId(), 5);
        mockMvc.perform(get("/api/v1/products/{id}", p30Id).header("Authorization", owner.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/products/{id}", p30Id).header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"name\":\"Updated Thirtieth\",\"version\":0}"))
                .andExpect(status().isOk());

        // Archive p30 (still 34 active > 30 so unarchive back to ACTIVE hits 402 PLAN_LIMIT_REACHED).
        mockMvc.perform(patch("/api/v1/products/{id}/status", p30Id).header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"status\":\"ARCHIVED\",\"version\":1}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/products/{id}/status", p30Id).header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"status\":\"ACTIVE\",\"version\":2}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("PLAN_LIMIT_REACHED"));

        // Staff limit: 1 on FREE. First invite -> 201, second -> 402.
        StaffTestApi staff = new StaffTestApi(mockMvc, mailSender);
        StaffTestApi.Member first = staff.inviteAndAccept(owner.bearer(), uniqueEmail("staff1"), "PACKER");

        mockMvc.perform(post("/api/v1/staff/invitations").header("Authorization", owner.bearer())
                        .contentType(JSON)
                        .content("{\"email\":\"%s\",\"role\":\"MODERATOR\"}".formatted(uniqueEmail("staff2"))))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("PLAN_LIMIT_REACHED"))
                .andExpect(jsonPath("$.details.limitType").value("STAFF_USERS"));

        // Disable first member, send second invite, then re-enabling first member fails with 402.
        mockMvc.perform(patch("/api/v1/staff/{id}/status", first.userId()).header("Authorization", owner.bearer())
                        .contentType(JSON).content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());
        staff.invite(owner.bearer(), uniqueEmail("staff2b"), "MODERATOR");

        mockMvc.perform(patch("/api/v1/staff/{id}/status", first.userId()).header("Authorization", owner.bearer())
                        .contentType(JSON).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("PLAN_LIMIT_REACHED"));
    }

    @Test
    void expirySweepAndMigrationAreIdempotent() throws Exception {
        TestOwner expiredOwner = createVerifiedOwner("sub-expire");
        TestOwner activeOwner = createVerifiedOwner("sub-active");

        Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
        Instant future = Instant.now().plus(10, ChronoUnit.DAYS);
        mongoTemplate.updateFirst(
                new Query(Criteria.where("shopId").is(new ObjectId(expiredOwner.shopId()))),
                new Update().set("plan", "STARTER").set("status", "ACTIVE").set("currentPeriodEnd", Date.from(past)),
                "subscriptions");
        mongoTemplate.updateFirst(
                new Query(Criteria.where("shopId").is(new ObjectId(activeOwner.shopId()))),
                new Update().set("plan", "PRO").set("status", "ACTIVE").set("currentPeriodEnd", Date.from(future)),
                "subscriptions");

        subscriptionJobs.runExpirySweep();
        assertThat(TenantContext.getShopId()).isNull();

        mockMvc.perform(get("/api/v1/subscription").header("Authorization", expiredOwner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        mockMvc.perform(get("/api/v1/subscription").header("Authorization", activeOwner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        Thread.sleep(250);
        long expiryLogs = mongoTemplate.count(
                new Query(Criteria.where("shopId").is(new ObjectId(expiredOwner.shopId()))
                        .and("action").is("PLAN_EXPIRED")),
                "audit_logs");
        assertThat(expiryLogs).isOne();

        // Migration backfill when subscription doc is absent.
        mongoTemplate.remove(
                new Query(Criteria.where("shopId").is(new ObjectId(expiredOwner.shopId()))),
                "subscriptions");
        assertThat(subscriptionMigrations.migrateExistingShops()).isGreaterThanOrEqualTo(1);
        assertThat(subscriptionMigrations.migrateExistingShops()).isZero();
        long countForShop = mongoTemplate.count(
                new Query(Criteria.where("shopId").is(new ObjectId(expiredOwner.shopId()))),
                "subscriptions");
        assertThat(countForShop).isOne();
    }
}
