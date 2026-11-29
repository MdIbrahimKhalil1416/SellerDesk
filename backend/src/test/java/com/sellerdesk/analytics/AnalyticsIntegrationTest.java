package com.sellerdesk.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.analytics.repository.AnalyticsQueryRepository;
import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.order.service.OrderFinalDatesMigration;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

/**
 * Analytics on fixed seed data with exact expected numbers ({@link AnalyticsSeed},
 * docs/modules/ANALYTICS.md §8), including Dhaka day / week / month boundaries.
 */
class AnalyticsIntegrationTest extends MongoIntegrationTestBase {

    private static final String OCT = "from=2026-10-01&to=2026-10-31";

    @Autowired
    private AnalyticsQueryRepository repository;

    @Autowired
    private OrderFinalDatesMigration backfill;

    private TestOwner owner;
    private AnalyticsSeed seed;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("analytics");
        seed = new AnalyticsSeed(mongoTemplate, owner.shopId(), 1).seed();
    }

    private String body(String path) throws Exception {
        return mockMvc.perform(get(path).header("Authorization", owner.bearer())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static long n(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    @Test
    void dailySalesPutEveryOrderOnItsDhakaDay() throws Exception {
        String json = body("/api/v1/analytics/sales?" + OCT + "&granularity=day");
        assertThat(JsonPath.<List<Object>>read(json, "$.buckets")).hasSize(31);
        Map<String, long[]> expected = Map.of(
                // order 2 at 23:30 stays on the 2nd; order 3 at 00:30 is on the 3rd (UTC would say the 2nd)
                "2026-10-02", new long[] {2, 0, 160_000, 0, 0},
                "2026-10-03", new long[] {2, 1, 150_000, 0, 0},
                "2026-10-04", new long[] {0, 0, 0, 1, 100_000},
                "2026-10-05", new long[] {0, 0, 0, 1, 60_000},
                "2026-10-09", new long[] {1, 0, 50_000, 0, 0},
                // order 6 at 23:59 on the 31st is in October
                "2026-10-31", new long[] {1, 0, 200_000, 0, 0});
        List<Map<String, Object>> buckets = JsonPath.read(json, "$.buckets");
        for (Map<String, Object> b : buckets) {
            long[] e = expected.getOrDefault((String) b.get("start"), new long[5]);
            assertThat(new long[] {num(b, "orders"), num(b, "cancelled"), num(b, "sales"), num(b, "deliveredOrders"),
                    num(b, "deliveredRevenue")}).as((String) b.get("start")).containsExactly(e);
        }
        assertThat(n(json, "$.totals.orders")).isEqualTo(6);
        assertThat(n(json, "$.totals.cancelled")).isEqualTo(1);
        assertThat(n(json, "$.totals.sales")).isEqualTo(560_000);
        assertThat(n(json, "$.totals.deliveredOrders")).isEqualTo(2);
        assertThat(n(json, "$.totals.deliveredRevenue")).isEqualTo(160_000);
        assertThat(n(json, "$.totals.averageOrderValue")).isEqualTo(112_000);
        assertThat(n(json, "$.totals.returnedOrders")).isEqualTo(1);
        assertThat(n(json, "$.totals.deliveryRate")).isEqualTo(6_667);
        assertThat(n(json, "$.totals.codCollected")).isEqualTo(155_000);
    }

    @Test
    void weeksStartOnSaturdayInDhaka() throws Exception {
        String json = body("/api/v1/analytics/sales?" + OCT + "&granularity=week");
        assertThat(JsonPath.<List<String>>read(json, "$.buckets[*].start"))
                .containsExactly("2026-09-26", "2026-10-03", "2026-10-10", "2026-10-17", "2026-10-24", "2026-10-31");
        // Friday 2 Oct 23:30 → week of 26 Sep; Saturday 3 Oct 00:30 → week of 3 Oct.
        assertThat(n(json, "$.buckets[0].orders")).isEqualTo(2);
        assertThat(n(json, "$.buckets[1].orders")).isEqualTo(3);
        assertThat(n(json, "$.buckets[1].sales")).isEqualTo(200_000);
        assertThat(n(json, "$.buckets[1].deliveredRevenue")).isEqualTo(160_000);
        assertThat(n(json, "$.buckets[5].sales")).isEqualTo(200_000);
    }

    @Test
    void monthsSplitAtDhakaMidnight() throws Exception {
        String json = body("/api/v1/analytics/sales?from=2026-10-01&to=2026-11-01&granularity=month");
        assertThat(JsonPath.<List<String>>read(json, "$.buckets[*].start")).containsExactly("2026-10-01", "2026-11-01");
        assertThat(n(json, "$.buckets[0].orders")).isEqualTo(6);
        // Order 7 at 00:30 on 1 Nov (18:30 UTC on 31 Oct) is November; so is order 6's delivery.
        assertThat(n(json, "$.buckets[1].orders")).isEqualTo(1);
        assertThat(n(json, "$.buckets[1].sales")).isEqualTo(30_000);
        assertThat(n(json, "$.buckets[1].deliveredRevenue")).isEqualTo(200_000);
    }

    @Test
    void topProductsAndVariants() throws Exception {
        String variants = body("/api/v1/analytics/top-products?" + OCT + "&level=variant");
        assertThat(JsonPath.<List<String>>read(variants, "$.rows[*].sku")).containsExactly("TEE-M", "TEE-L", "CAP-1");
        assertThat(JsonPath.<List<Number>>read(variants, "$.rows[*].revenue")).extracting(Number::longValue)
                .containsExactly(225_000L, 180_000L, 90_000L);
        assertThat(JsonPath.<List<Number>>read(variants, "$.rows[*].quantity")).extracting(Number::longValue)
                .containsExactly(5L, 2L, 2L);
        assertThat(JsonPath.<List<Number>>read(variants, "$.rows[*].orders")).extracting(Number::longValue)
                .containsExactly(2L, 1L, 2L);

        String products = body("/api/v1/analytics/top-products?" + OCT + "&by=quantity");
        assertThat(JsonPath.<List<String>>read(products, "$.rows[*].productName")).containsExactly("Tee", "Cap");
        assertThat(n(products, "$.rows[0].revenue")).isEqualTo(405_000);
        assertThat(n(products, "$.rows[0].quantity")).isEqualTo(7);
        assertThat(n(products, "$.rows[0].orders")).isEqualTo(3);
        assertThat(JsonPath.<List<Object>>read(body("/api/v1/analytics/top-products?" + OCT + "&limit=1"), "$.rows")).hasSize(1);
    }

    @Test
    void funnelSourcesReturnsAndCouriers() throws Exception {
        String funnel = body("/api/v1/analytics/funnel?" + OCT);
        assertThat(JsonPath.<List<Number>>read(funnel, "$.steps[*].count")).extracting(Number::longValue)
                .containsExactly(6L, 4L, 4L, 4L, 3L);
        assertThat(n(funnel, "$.steps[1].rate")).isEqualTo(6_667);
        assertThat(n(funnel, "$.steps[4].rate")).isEqualTo(5_000);
        assertThat(n(funnel, "$.returned")).isOne();
        assertThat(n(funnel, "$.cancelledBeforeShipping")).isOne();
        assertThat(n(funnel, "$.stillOpen")).isOne();

        String sources = body("/api/v1/analytics/sources?" + OCT);
        assertThat(JsonPath.<List<String>>read(sources, "$.rows[*].source"))
                .containsExactly("FACEBOOK", "MESSENGER", "WHATSAPP", "PHONE", "OTHER");
        assertThat(JsonPath.<List<Number>>read(sources, "$.rows[*].orders")).extracting(Number::longValue)
                .containsExactly(3L, 1L, 1L, 1L, 0L);
        assertThat(JsonPath.<List<Number>>read(sources, "$.rows[*].sales")).extracting(Number::longValue)
                .containsExactly(300_000L, 60_000L, 0L, 200_000L, 0L);
        assertThat(n(sources, "$.rows[0].deliveryRate")).isEqualTo(3_333);
        assertThat(JsonPath.<Object>read(sources, "$.rows[2].deliveryRate")).isNull();

        String returns = body("/api/v1/analytics/returns?" + OCT);
        assertThat(n(returns, "$.rto.count")).isOne();
        assertThat(n(returns, "$.rto.base")).isEqualTo(3);
        assertThat(n(returns, "$.rto.rate")).isEqualTo(3_333);
        assertThat(n(returns, "$.afterDelivery.rate")).isEqualTo(5_000);
        assertThat(n(returns, "$.totalLoss")).isEqualTo(12_000);
        assertThat(JsonPath.<List<String>>read(returns, "$.byReason[*].reason"))
                .containsExactlyInAnyOrder("WRONG_ITEM", "CUSTOMER_REFUSED");

        String couriers = body("/api/v1/analytics/couriers?" + OCT);
        assertThat(n(couriers, "$.rows[0].delivered")).isEqualTo(2);
        assertThat(n(couriers, "$.rows[0].returned")).isOne();
        assertThat(n(couriers, "$.rows[0].successRate")).isEqualTo(6_667);
        assertThat(n(couriers, "$.rows[0].codMismatches")).isOne();
        assertThat(n(couriers, "$.rows[0].collected")).isEqualTo(155_000);
        assertThat(n(couriers, "$.rows[0].averageDeliveryHours")).isEqualTo(48);
    }

    @Test
    void overviewAndNowNumbers() throws Exception {
        String overview = body("/api/v1/analytics/overview?" + OCT);
        assertThat(n(overview, "$.orders")).isEqualTo(6);
        assertThat(n(overview, "$.sales")).isEqualTo(560_000);
        assertThat(n(overview, "$.deliveredRevenue")).isEqualTo(160_000);
        assertThat(n(overview, "$.averageOrderValue")).isEqualTo(112_000);
        assertThat(n(overview, "$.deliveryRate")).isEqualTo(6_667);
        assertThat(n(overview, "$.rtoRate")).isEqualTo(3_333);
        assertThat(n(overview, "$.courierSuccessRate")).isEqualTo(6_667);
        assertThat(n(overview, "$.codOutstanding")).isZero();
        assertThat(n(body("/api/v1/analytics/stock"), "$.low")).isZero();
        assertThat(JsonPath.<List<Object>>read(body("/api/v1/analytics/cod-outstanding"), "$.couriers")).isEmpty();
    }

    @Test
    void anEmptyShopGetsZerosNotErrors() throws Exception {
        TestOwner empty = createVerifiedOwner("analytics-empty");
        String json = mockMvc.perform(get("/api/v1/analytics/sales?" + OCT).header("Authorization", empty.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Object>>read(json, "$.buckets")).hasSize(31);
        assertThat(n(json, "$.totals.sales")).isZero();
        assertThat(JsonPath.<Object>read(json, "$.totals.deliveryRate")).isNull();
        mockMvc.perform(get("/api/v1/analytics/overview").header("Authorization", empty.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orders").value(0));
        mockMvc.perform(get("/api/v1/analytics/top-products?" + OCT).header("Authorization", empty.bearer()))
                .andExpect(jsonPath("$.rows").isEmpty());
    }

    @Test
    void answersAreCachedPerShopAndRange() throws Exception {
        String first = body("/api/v1/analytics/funnel?" + OCT);
        // A new order in the range: the cached answer stays for up to 2 minutes...
        mongoTemplate.insert(new Document("shopId", new ObjectId(owner.shopId())).append("status", "PENDING")
                .append("createdAt", Date.from(AnalyticsSeed.dhaka("2026-10-20T10:00")))
                .append("statusHistory", List.of(new Document("to", "PENDING"))), "orders");
        assertThat(body("/api/v1/analytics/funnel?" + OCT)).isEqualTo(first);
        // ...but another range is computed fresh.
        assertThat(n(body("/api/v1/analytics/funnel?from=2026-10-01&to=2026-10-30"), "$.created")).isEqualTo(6);
    }

    @Test
    void validationAndPermissions() throws Exception {
        for (String bad : List.of("from=2026-10-05&to=2026-10-04", "from=2026-10-01", "from=2025-01-01&to=2026-10-01",
                "from=2026-01-01&to=2026-10-31&granularity=day", "from=x&to=2026-10-01", OCT + "&granularity=hour",
                "from=2026-10-01&to=2099-01-01")) {
            mockMvc.perform(get("/api/v1/analytics/sales?" + bad).header("Authorization", owner.bearer()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        String accountant = bearerForStaff(owner.shopId(), Role.ACCOUNTANT);
        mockMvc.perform(get("/api/v1/analytics/overview?" + OCT).header("Authorization", accountant)).andExpect(status().isOk());
        for (Role role : List.of(Role.MODERATOR, Role.PACKER)) {
            String bearer = bearerForStaff(owner.shopId(), role);
            for (String path : List.of("overview", "sales", "top-products", "funnel", "sources", "returns", "couriers",
                    "cod-outstanding", "stock")) {
                mockMvc.perform(get("/api/v1/analytics/" + path).header("Authorization", bearer))
                        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
            }
        }
        String noAnalytics = bearerForStaff(owner.shopId(), Role.ACCOUNTANT, Set.of(Permission.REPORT_VIEW));
        mockMvc.perform(get("/api/v1/analytics/sales").header("Authorization", noAnalytics)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/analytics/sales").header("Authorization", bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/analytics/sales")).andExpect(status().isUnauthorized());
    }

    @Test
    void salesAndTopProductsUseTheShopDateIndex() {
        AnalyticsRange range = AnalyticsRange.parse("2026-10-01", "2026-10-31", Clock.systemUTC());
        for (List<Document> pipeline : List.of(repository.salesCreated(owner.shopId(), range, AnalyticsRange.Granularity.DAY),
                repository.topProducts(owner.shopId(), range, true, false, 10))) {
            String plan = mongoTemplate.getCollection("orders").aggregate(pipeline).explain().toJson();
            assertThat(plan).contains("shopId_createdAt_id").doesNotContain("COLLSCAN");
        }
    }

    @Test
    void finalDatesAreBackfilledFromTheHistoryOnce() {
        ObjectId id = new ObjectId();
        Date at = Date.from(AnalyticsSeed.dhaka("2026-09-10T12:00"));
        mongoTemplate.insert(new Document("_id", id).append("shopId", new ObjectId(owner.shopId())).append("status", "DELIVERED")
                .append("statusHistory", List.of(new Document("to", "PENDING").append("at", new Date(0)),
                        new Document("to", "DELIVERED").append("at", at))), "orders");

        assertThat(backfill.backfill()).isOne();
        assertThat(mongoTemplate.findOne(new Query(Criteria.where("_id").is(id)), Document.class, "orders").getDate("deliveredAt"))
                .isEqualTo(at);
        assertThat(backfill.backfill()).isZero();
    }

    private static long num(Map<String, Object> m, String key) {
        return ((Number) m.get(key)).longValue();
    }
}
