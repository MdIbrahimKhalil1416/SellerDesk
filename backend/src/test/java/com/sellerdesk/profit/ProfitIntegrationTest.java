package com.sellerdesk.profit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.inventory.InventoryTestApi;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.profit.service.ProfitCacheGenerations;
import com.sellerdesk.returns.ReturnTestApi;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Profit against a real MongoDB with the worked example of docs/modules/PROFIT.md §9.1
 * ({@link ProfitSeed}): every number is the one computed by hand in the design.
 */
class ProfitIntegrationTest extends MongoIntegrationTestBase {

    private static final String NOV = "from=2026-11-01&to=2026-11-30";

    @Autowired
    private ProfitCacheGenerations generations;

    private TestOwner owner;
    private ProfitSeed seed;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("profit");
        seed = new ProfitSeed(mongoTemplate, owner.shopId(), 1).seed();
    }

    private ResultActions getAs(String bearer, String path) throws Exception {
        return mockMvc.perform(get("/api/v1/profit/" + path).header("Authorization", bearer));
    }

    private String body(String path) throws Exception {
        return getAs(owner.bearer(), path).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    // ==== Summary =========================================================================

    @Test
    void workedExampleSummary() throws Exception {
        getAs(owner.bearer(), "summary?" + NOV)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-11-01"))
                .andExpect(jsonPath("$.to").value("2026-11-30"))
                .andExpect(jsonPath("$.revenue").value(343_000))
                .andExpect(jsonPath("$.costOfGoods").value(200_000))
                .andExpect(jsonPath("$.grossProfit").value(143_000))
                .andExpect(jsonPath("$.grossMarginBasisPoints").value(4169))
                .andExpect(jsonPath("$.courierCharges").value(18_000))
                .andExpect(jsonPath("$.codFees").value(3_430))
                .andExpect(jsonPath("$.returnFees").value(12_000))
                .andExpect(jsonPath("$.damagedCost").value(30_000))
                .andExpect(jsonPath("$.missingCost").value(0))
                .andExpect(jsonPath("$.expenses").value(55_000))
                .andExpect(jsonPath("$.netProfit").value(24_570))
                .andExpect(jsonPath("$.includedOrders").value(3))
                // O3 MUG has no cost, O4 was shipped by hand; O5 (RTO), O6 (cancelled), O7 (October) are not delivered in November.
                .andExpect(jsonPath("$.excludedOrders.count").value(2))
                .andExpect(jsonPath("$.excludedOrders.revenue").value(92_000))
                .andExpect(jsonPath("$.excludedOrders.costUnknown.count").value(1))
                .andExpect(jsonPath("$.excludedOrders.costUnknown.revenue").value(36_000))
                .andExpect(jsonPath("$.excludedOrders.feesUnknown.count").value(1))
                .andExpect(jsonPath("$.excludedOrders.feesUnknown.revenue").value(56_000))
                .andExpect(jsonPath("$.includedReturns").value(2))
                .andExpect(jsonPath("$.excludedReturns.count").value(0))
                .andExpect(jsonPath("$.pendingReturns").value(1))
                .andExpect(jsonPath("$.afterDeliveryReturns.count").value(1))
                .andExpect(jsonPath("$.afterDeliveryReturns.units").value(1));
    }

    @Test
    void theSameNumbersWhateverTheServersTimezone() throws Exception {
        TimeZone original = TimeZone.getDefault();
        try {
            for (String zone : List.of("UTC", "Asia/Dhaka", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone));
                generations.bump(owner.shopId()); // no cached answer: compute again in this zone
                String json = body("summary?" + NOV);
                assertThat(num(json, "$.netProfit")).as(zone).isEqualTo(24_570);
                assertThat(num(json, "$.includedOrders")).as(zone).isEqualTo(3);  // O8 at 23:59 Dhaka on the 30th is in
                assertThat(num(json, "$.expenses")).as(zone).isEqualTo(55_000);    // E3 on the 30th in, E5 on Oct 31 out
            }
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void october31IsALossOfItsOwn() throws Exception {
        String json = body("summary?from=2026-10-31&to=2026-10-31");
        // O7 (23:30 Dhaka on Oct 31): 56000 − 30000 − 6000 − 560; E5 30000.
        assertThat(num(json, "$.revenue")).isEqualTo(56_000);
        assertThat(num(json, "$.expenses")).isEqualTo(30_000);
        assertThat(num(json, "$.netProfit")).isEqualTo(-10_560);
        assertThat(num(json, "$.includedReturns")).isZero();
    }

    @Test
    void cancelledAndReturnedOrdersNeverCount() throws Exception {
        // Only the RTO order O5 and the cancelled O6 in the range: no revenue, no cost, no fees.
        mongoTemplate.getCollection("orders").deleteMany(new Document("status", "DELIVERED"));
        String json = body("summary?" + NOV);
        assertThat(num(json, "$.revenue")).isZero();
        assertThat(num(json, "$.costOfGoods")).isZero();
        assertThat(num(json, "$.courierCharges")).isZero();
        assertThat(num(json, "$.includedOrders")).isZero();
        assertThat(num(json, "$.excludedOrders.count")).isZero();
        // O5's return loss still counts: fee 6000 + 1 damaged TEE 30000; R2 (after delivery) fee 6000.
        assertThat(num(json, "$.returnFees")).isEqualTo(12_000);
        assertThat(num(json, "$.damagedCost")).isEqualTo(30_000);
        assertThat(num(json, "$.netProfit")).isEqualTo(-12_000 - 30_000 - 55_000);
    }

    @Test
    void anItemWithUnitCostNullIsUnknownLikeAMissingField() throws Exception {
        // O1's item gets unitCost: null (not missing): O1 is left out like O3.
        mongoTemplate.getCollection("orders").updateOne(new Document("_id", seed.orders.get(0)),
                new Document("$set", new Document("items.0.unitCost", null)));
        String json = body("summary?" + NOV);
        assertThat(num(json, "$.includedOrders")).isEqualTo(2);
        assertThat(num(json, "$.revenue")).isEqualTo(96_000 + 46_000);
        assertThat(num(json, "$.costOfGoods")).isEqualTo(55_000 + 25_000);
        assertThat(num(json, "$.excludedOrders.costUnknown.count")).isEqualTo(2);
        assertThat(num(json, "$.excludedOrders.costUnknown.revenue")).isEqualTo(201_000 + 36_000);
    }

    @Test
    void aReceivedReturnWithoutLossIsLeftOutAndCounted() throws Exception {
        mongoTemplate.getCollection("returns").updateOne(new Document("kind", "RTO"),
                new Document("$unset", new Document("returnShippingLoss", "")));
        String json = body("summary?" + NOV);
        assertThat(num(json, "$.includedReturns")).isEqualTo(1);
        assertThat(num(json, "$.excludedReturns.lossNotEntered")).isEqualTo(1);
        assertThat(num(json, "$.returnFees")).isEqualTo(6_000);
        assertThat(num(json, "$.damagedCost")).isZero();
    }

    // ==== Products, categories, excluded orders ===========================================

    @Test
    void marginPerProduct() throws Exception {
        String json = body("products?" + NOV);
        // Costed orders O1, O2, O4, O8 (O4's fees do not matter per product).
        assertThat(JsonPath.<List<String>>read(json, "$.rows[*].name")).containsExactly("Tee", "Cap");
        assertThat(num(json, "$.rows[0].quantity")).isEqualTo(6);
        assertThat(num(json, "$.rows[0].revenue")).isEqualTo(300_000);
        assertThat(num(json, "$.rows[0].cost")).isEqualTo(180_000);
        assertThat(num(json, "$.rows[0].grossProfit")).isEqualTo(120_000);
        assertThat(num(json, "$.rows[0].marginBasisPoints")).isEqualTo(4000);
        assertThat(num(json, "$.rows[1].quantity")).isEqualTo(2);
        assertThat(num(json, "$.rows[1].revenue")).isEqualTo(80_000);
        assertThat(num(json, "$.rows[1].cost")).isEqualTo(50_000);
        assertThat(num(json, "$.rows[1].grossProfit")).isEqualTo(30_000);
        assertThat(num(json, "$.rows[1].marginBasisPoints")).isEqualTo(3750);
        assertThat(JsonPath.<String>read(json, "$.rows[0].productId")).isEqualTo(seed.tee.toHexString());
        assertThat(JsonPath.<List<String>>read(json, "$.uncosted[*].name")).containsExactly("Mug");
        assertThat(num(json, "$.uncosted[0].excludedUnits")).isEqualTo(1);
        assertThat(num(json, "$.uncosted[0].excludedRevenue")).isEqualTo(30_000);

        String variants = body("products?" + NOV + "&level=variant&sort=margin&limit=1");
        assertThat(JsonPath.<List<String>>read(variants, "$.rows[*].sku")).containsExactly("TEE");
        assertThat(JsonPath.<String>read(variants, "$.rows[0].variantId")).isEqualTo(seed.teeVariant.toHexString());
    }

    @Test
    void expensesByCategoryHasAllSixAndSkipsArchived() throws Exception {
        String json = body("expenses-by-category?" + NOV);
        assertThat(JsonPath.<List<String>>read(json, "$.categories[*].category"))
                .containsExactly("ADS", "PACKAGING", "SALARY", "RENT", "UTILITIES", "OTHER");
        assertThat(JsonPath.<List<Integer>>read(json, "$.categories[*].total")).containsExactly(30_000, 5_000, 0, 20_000, 0, 0);
        assertThat(num(json, "$.total")).isEqualTo(55_000);
        assertThat(num(json, "$.count")).isEqualTo(3);
    }

    @Test
    void excludedOrdersNewestDeliveryFirstWithReasons() throws Exception {
        String json = body("excluded-orders?" + NOV);
        assertThat(num(json, "$.totalElements")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(json, "$.content[*].orderId"))
                .containsExactly(seed.orders.get(3).toHexString(), seed.orders.get(2).toHexString()); // O4 (11-15), O3 (11-12)
        assertThat(JsonPath.<List<String>>read(json, "$.content[0].reasons")).containsExactly("FEES_UNKNOWN");
        assertThat(JsonPath.<List<String>>read(json, "$.content[1].reasons")).containsExactly("COST_UNKNOWN");
        assertThat(JsonPath.<String>read(json, "$.content[1].orderNumber")).isEqualTo("SD-9003");

        String cost = body("excluded-orders?" + NOV + "&reason=COST_UNKNOWN");
        assertThat(JsonPath.<List<String>>read(cost, "$.content[*].orderId")).containsExactly(seed.orders.get(2).toHexString());
    }

    // ==== Cache ===========================================================================

    @Test
    void anExpenseIsVisibleAtOnceOtherChangesAfterTheTtl() throws Exception {
        assertThat(num(body("summary?" + NOV), "$.expenses")).isEqualTo(55_000);

        // A change behind the API's back (like an order write): still the cached number.
        mongoTemplate.getCollection("expenses").updateOne(new Document("category", "ADS"),
                new Document("$set", new Document("amount", 31_000L)));
        assertThat(num(body("summary?" + NOV), "$.expenses")).isEqualTo(55_000);

        // An expense recorded through the API: the shop's cache is bypassed at once.
        mockMvc.perform(post("/api/v1/expenses").header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"%s\",\"category\":\"PACKAGING\",\"amount\":1000,\"expenseDate\":\"2026-11-20\"}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isCreated());
        assertThat(num(body("summary?" + NOV), "$.expenses")).isEqualTo(31_000 + 5_000 + 20_000 + 1_000);
        assertThat(num(body("expenses-by-category?" + NOV), "$.total")).isEqualTo(57_000);
    }

    // ==== Validation and permissions ======================================================

    @Test
    void rangeValidation() throws Exception {
        String tomorrow = LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")).plusDays(1).toString();
        for (String q : List.of("from=2026-11-30&to=2026-11-01", "from=2025-01-01&to=2026-01-02", "from=2026-11-01",
                "from=2026-11-01&to=" + tomorrow, "from=2026-13-01&to=2026-13-02")) {
            getAs(owner.bearer(), "summary?" + q).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        getAs(owner.bearer(), "products?" + NOV + "&limit=51").andExpect(status().isBadRequest());
        getAs(owner.bearer(), "products?" + NOV + "&level=shop").andExpect(status().isBadRequest());
        getAs(owner.bearer(), "excluded-orders?" + NOV + "&reason=OTHER").andExpect(status().isBadRequest());
    }

    @Test
    void permissions() throws Exception {
        String accountant = bearerForStaff(owner.shopId(), Role.ACCOUNTANT);
        String onlyExpenses = bearerForStaff(owner.shopId(), Role.ACCOUNTANT, Set.of(Permission.EXPENSE_MANAGE));
        for (String path : List.of("summary?" + NOV, "products?" + NOV, "expenses-by-category?" + NOV, "excluded-orders?" + NOV)) {
            getAs(owner.bearer(), path).andExpect(status().isOk());
            getAs(accountant, path).andExpect(status().isOk());
            getAs(bearerForStaff(owner.shopId(), Role.MODERATOR), path).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            getAs(bearerForStaff(owner.shopId(), Role.PACKER), path).andExpect(status().isForbidden());
            getAs(onlyExpenses, path).andExpect(status().isForbidden());
            getAs(bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of()), path).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/profit/" + path)).andExpect(status().isUnauthorized());
        }
    }

    // ==== Cost snapshot on orders and returns (docs/modules/PROFIT.md §3) ===================

    @Test
    void ordersAndReturnsSnapshotTheCostPrice() throws Exception {
        ProductTestApi products = new ProductTestApi(mockMvc);
        OrderTestApi orders = new OrderTestApi(mockMvc);
        String product = products.createOk(owner.bearer(), "Snapshot Tee", "SNAP-S", "SNAP-M"); // costPrice 500 each
        String small = ProductTestApi.variantId(product, 0);
        String medium = ProductTestApi.variantId(product, 1);
        new InventoryTestApi(mockMvc).restockOk(owner.bearer(), small, 10);
        new InventoryTestApi(mockMvc).restockOk(owner.bearer(), medium, 10);
        String first = orders.createOrder(owner.bearer(), small, 1);

        // The cost price changes later: the order keeps its snapshot.
        mongoTemplate.getCollection("products").updateOne(new Document("_id", new ObjectId(ProductTestApi.id(product))),
                new Document("$set", new Document("variants.$[].costPrice", 900L)));
        String second = orders.createOrder(owner.bearer(), small, 1);
        assertThat(unitCosts(first)).containsExactly(500L);
        assertThat(unitCosts(second)).containsExactly(900L);

        // A PENDING edit: the existing item keeps 500, a new item takes today's 900.
        long version = OrderTestApi.version(orders.fetch(owner.bearer(), first));
        mockMvc.perform(OrderTestApi.updateRequest(first, version,
                        List.of(OrderTestApi.line(small, 2), OrderTestApi.line(medium, 1)), "")
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk());
        assertThat(unitCosts(first)).containsExactly(500L, 900L);

        // Shown only with REPORT_VIEW.
        orders.getOrder(owner.bearer(), first).andExpect(jsonPath("$.items[0].unitCost").value(500));
        orders.getOrder(bearerForStaff(owner.shopId(), Role.MODERATOR), first)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].unitCost").doesNotExist());

        // A return copies the order item's cost.
        ReturnTestApi returns = new ReturnTestApi(mockMvc);
        String delivered = returns.orderIn(owner.bearer(), "DELIVERED", ReturnTestApi.line(small, 2));
        String returnId = returns.createOk(owner.bearer(), delivered, ReturnTestApi.line(small, 1));
        Document stored = mongoTemplate.findById(new ObjectId(returnId), Document.class, "returns");
        assertThat(stored.getList("items", Document.class).get(0).getLong("unitCost")).isEqualTo(900L);
        mockMvc.perform(get("/api/v1/returns/{id}", returnId).header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.items[0].unitCost").value(900));
    }

    private List<Long> unitCosts(String orderId) {
        Document order = mongoTemplate.findById(new ObjectId(orderId), Document.class, "orders");
        return order.getList("items", Document.class).stream().map(i -> i.getLong("unitCost")).toList();
    }
}
