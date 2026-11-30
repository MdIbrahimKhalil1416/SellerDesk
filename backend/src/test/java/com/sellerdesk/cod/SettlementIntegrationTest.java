package com.sellerdesk.cod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.courier.CourierTestApi;
import com.sellerdesk.courier.provider.mock.MockCourierProvider;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;

/**
 * COD reconciliation against a real MongoDB with the mock courier (docs/modules/COD.md §8):
 * payouts, settlements, payments, disputes, voids, locking and the outstanding summary.
 */
class SettlementIntegrationTest extends MongoIntegrationTestBase {

    @Autowired
    private MockCourierProvider mockCourier;

    private CodTestApi api;
    private TestOwner owner;

    @BeforeEach
    void setUp() throws Exception {
        mockCourier.reset();
        api = new CodTestApi(mockMvc);
        owner = createVerifiedOwner("cod");
    }

    // ==== Payouts and the unsettled list ==================================================

    @Test
    void deliveredAndReturnedShipmentsGetTheirPayoutAndASettlementAddsThemUp() throws Exception {
        // 5 units each (COD ৳110): two such deliveries outweigh one ৳60 return fee, so the courier
        // owes the shop and the settlement is allowed (2 units, COD ৳80, would add up below zero).
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-D1", 5);
        CodTestApi.Parcel d2 = api.delivered(owner.bearer(), "COD-D2", 5);
        CodTestApi.Parcel r1 = api.returned(owner.bearer(), "COD-R1");
        // Delivered: COD − ৳60 − 1 %. Returned: −৳60.
        assertThat(d1.expectedPayout()).isEqualTo(d1.codAmount() - 6_000 - (d1.codAmount() + 50) / 100);
        assertThat(r1.expectedPayout()).isEqualTo(-6_000);

        String list = body(get("/api/v1/cod/shipments/unsettled"));
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isEqualTo(3);
        assertThat(payoutOf(list, d1.shipmentId())).isEqualTo(d1.expectedPayout());
        assertThat(payoutOf(list, r1.shipmentId())).isEqualTo(-6_000);
        assertThat(JsonPath.<Integer>read(body(get("/api/v1/cod/shipments/unsettled?outcome=RETURNED")), "$.totalElements")).isOne();

        String settlement = api.createOk(owner.bearer(), d1.shipmentId(), d2.shipmentId(), r1.shipmentId());
        long expected = d1.expectedPayout() + d2.expectedPayout() + r1.expectedPayout();
        assertThat(number(settlement, "$.expectedAmount")).isEqualTo(expected);
        assertThat(number(settlement, "$.difference")).isEqualTo(-expected);
        assertThat(JsonPath.<String>read(settlement, "$.status")).isEqualTo("PENDING");
        assertThat(JsonPath.<String>read(settlement, "$.number")).isEqualTo("STL-1");
        assertThat(JsonPath.<List<String>>read(settlement, "$.items[*].outcome")).containsExactly("DELIVERED", "DELIVERED", "RETURNED");

        for (CodTestApi.Parcel p : List.of(d1, d2, r1)) {
            Document s = shipment(p.shipmentId());
            assertThat(s.getString("settlementState")).isEqualTo("IN_SETTLEMENT");
            assertThat(s.get("settlementId")).isEqualTo(new ObjectId(CodTestApi.id(settlement)));
        }
        assertThat(JsonPath.<Integer>read(body(get("/api/v1/cod/shipments/unsettled")), "$.totalElements")).isZero();
    }

    @Test
    void aSettlementOfReturnsOnlyIsRefused() throws Exception {
        CodTestApi.Parcel r1 = api.returned(owner.bearer(), "COD-R2");
        api.create(owner.bearer(), r1.shipmentId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETTLEMENT_NOT_POSITIVE"));
    }

    // ==== One settlement per shipment ======================================================

    @Test
    void aShipmentCannotJoinTwoSettlements() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-X1");
        CodTestApi.Parcel d2 = api.delivered(owner.bearer(), "COD-X2");
        api.createOk(owner.bearer(), d1.shipmentId());

        api.create(owner.bearer(), d2.shipmentId(), d1.shipmentId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHIPMENT_NOT_SETTLEABLE"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("shipmentIds[1]"));
        assertThat(mongoTemplate.count(new Query(), "cod_settlements")).isOne();
        assertThat(shipment(d2.shipmentId()).getString("settlementState")).isEqualTo("OPEN");
    }

    @Test
    void twoParallelSettlementsWithTheSameShipmentLetOnlyOneWin() throws Exception {
        CodTestApi.Parcel shared = api.delivered(owner.bearer(), "COD-P0");
        CodTestApi.Parcel a = api.delivered(owner.bearer(), "COD-P1");
        CodTestApi.Parcel b = api.delivered(owner.bearer(), "COD-P2");

        List<Integer> statuses = runInParallel(2, i -> api.create(owner.bearer(), shared.shipmentId(),
                i == 0 ? a.shipmentId() : b.shipmentId()).andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(mongoTemplate.count(new Query(), "cod_settlements")).isOne();
        Document settlement = mongoTemplate.findOne(new Query(), Document.class, "cod_settlements");
        assertThat(shipment(shared.shipmentId()).get("settlementId")).isEqualTo(settlement.get("_id"));
        // The loser's own shipment was not claimed.
        long open = mongoTemplate.count(new Query(Criteria.where("settlementState").is("OPEN")), "shipments");
        assertThat(open).isOne();
    }

    @Test
    void theSameRequestIdReturnsTheFirstSettlement() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-Q1");
        String requestId = UUID.randomUUID().toString();
        String first = CodTestApi.id(mockMvc.perform(CodTestApi.createRequest(requestId, List.of(d1.shipmentId()), "")
                .header("Authorization", owner.bearer())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        mockMvc.perform(CodTestApi.createRequest(requestId, List.of(d1.shipmentId()), "").header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first));
        assertThat(mongoTemplate.count(new Query(), "cod_settlements")).isOne();
    }

    // ==== Payments =========================================================================

    @Test
    void partialThenFullPaymentAndTheDifferenceIsAlwaysRecomputed() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-M1");
        CodTestApi.Parcel d2 = api.delivered(owner.bearer(), "COD-M2");
        String id = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId(), d2.shipmentId()));
        long expected = d1.expectedPayout() + d2.expectedPayout();

        api.pay(owner.bearer(), id, expected - 500)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.receivedAmount").value(expected - 500))
                .andExpect(jsonPath("$.difference").value(-500));
        api.pay(owner.bearer(), id, 500)
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.difference").value(0))
                .andExpect(jsonPath("$.payments.length()").value(2));
        api.pay(owner.bearer(), id, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETTLEMENT_CLOSED"));

        // A client-sent difference / status is ignored.
        mockMvc.perform(post("/api/v1/cod/settlements/{id}/dispute", id).header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\",\"difference\":0,\"status\":\"VOID\"}"))
                .andExpect(jsonPath("$.status").value("DISPUTED"))
                .andExpect(jsonPath("$.difference").value(0));
    }

    @Test
    void theSamePaymentSentTwiceIsRecordedOnceAndOverpaymentShowsAsPositiveDifference() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-O1");
        String id = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId()));
        String requestId = UUID.randomUUID().toString();
        long paid = d1.expectedPayout() + 1_000;

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(CodTestApi.paymentRequest(id, requestId, paid).header("Authorization", owner.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SETTLED"))
                    .andExpect(jsonPath("$.difference").value(1_000))
                    .andExpect(jsonPath("$.payments.length()").value(1));
        }
    }

    @Test
    void decimalMoneyIsRefused() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-F1");
        String id = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId()));
        mockMvc.perform(post("/api/v1/cod/settlements/{id}/payments", id).header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"%s\",\"amount\":100.5,\"receivedAt\":\"2026-11-28T10:00:00Z\",\"method\":\"CASH\"}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    // ==== Dispute and void =================================================================

    @Test
    void aDisputeKeepsPaymentsAndResolvesBackToTheAmounts() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-DS");
        String id = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId()));

        mockMvc.perform(CodTestApi.reasonRequest(id, "dispute", "Courier says it was returned").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.status").value("DISPUTED"))
                .andExpect(jsonPath("$.disputeReason").value("Courier says it was returned"))
                .andExpect(jsonPath("$.allowedActions").value(org.hamcrest.Matchers.hasItem("RESOLVE")));
        api.pay(owner.bearer(), id, 100).andExpect(jsonPath("$.status").value("DISPUTED"));
        mockMvc.perform(post("/api/v1/cod/settlements/{id}/resolve", id).header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Proof of delivery sent\"}"))
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.notes").value("Dispute resolved: Proof of delivery sent"));
        mockMvc.perform(post("/api/v1/cod/settlements/{id}/resolve", id).header("Authorization", owner.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SETTLEMENT_STATUS"));
    }

    @Test
    void voidGivesTheShipmentsBackAndOnlyWithoutPayments() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-V1");
        String id = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId()));

        mockMvc.perform(CodTestApi.reasonRequest(id, "void", "Wrong courier statement").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.status").value("VOID"))
                .andExpect(jsonPath("$.items.length()").value(1));
        assertThat(shipment(d1.shipmentId()).getString("settlementState")).isEqualTo("OPEN");
        assertThat(shipment(d1.shipmentId()).containsKey("settlementId")).isFalse();

        // Usable again in a new settlement; that one cannot be voided after a payment.
        String second = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId()));
        api.pay(owner.bearer(), second, 100);
        mockMvc.perform(CodTestApi.reasonRequest(second, "void", "oops").header("Authorization", owner.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SETTLEMENT_STATUS"));
    }

    // ==== Missing fees and locking =========================================================

    @Test
    void missingFeesAreEnteredByHandAndASettledShipmentIsLocked() throws Exception {
        CodTestApi.Parcel d1 = api.deliveredWithoutFees(owner.bearer(), "COD-N1");
        assertThat(JsonPath.<Integer>read(body(get("/api/v1/cod/shipments/unsettled")), "$.totalElements")).isZero();
        assertThat(JsonPath.<Integer>read(body(get("/api/v1/cod/shipments/missing-fees")), "$.totalElements")).isOne();
        api.create(owner.bearer(), d1.shipmentId()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHIPMENT_NOT_SETTLEABLE"));

        mockMvc.perform(fees(d1.shipmentId(), "{\"courierCharge\":6000,\"codFee\":900}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expectedPayout").value(d1.codAmount() - 6_900));
        assertThat(JsonPath.<Integer>read(body(get("/api/v1/cod/shipments/unsettled")), "$.totalElements")).isOne();

        api.createOk(owner.bearer(), d1.shipmentId());
        mockMvc.perform(fees(d1.shipmentId(), "{\"codFee\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHIPMENT_LOCKED"));
        Document s = shipment(d1.shipmentId());
        assertThat(s.getLong("codFee")).isEqualTo(900L);
        assertThat(s.getLong("expectedPayout")).isEqualTo(d1.codAmount() - 6_900);
    }

    @Test
    void aLateDeliveredWebhookNeverChangesASettledShipment() throws Exception {
        CourierTestApi courier = new CourierTestApi(mockMvc);
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-L1");
        api.createOk(owner.bearer(), d1.shipmentId());
        Document before = shipment(d1.shipmentId());

        String consignment = before.getString("consignmentId");
        courier.webhook(CourierTestApi.webhookJson(UUID.randomUUID().toString(), consignment, "delivered",
                ",\"collectedAmount\":1,\"courierCharge\":1,\"codFee\":1")).andExpect(status().isOk());

        Document after = shipment(d1.shipmentId());
        for (String field : List.of("collectedAmount", "courierCharge", "codFee", "expectedPayout", "settlementId")) {
            assertThat(after.get(field)).as(field).isEqualTo(before.get(field));
        }
    }

    // ==== Lists and summary ================================================================

    @Test
    void outstandingSummaryCombinesUnsettledShipmentsAndOpenSettlements() throws Exception {
        CodTestApi.Parcel d1 = api.delivered(owner.bearer(), "COD-S1");
        CodTestApi.Parcel d2 = api.delivered(owner.bearer(), "COD-S2");
        CodTestApi.Parcel d3 = api.delivered(owner.bearer(), "COD-S3");
        String id = CodTestApi.id(api.createOk(owner.bearer(), d1.shipmentId(), d2.shipmentId()));
        api.pay(owner.bearer(), id, 1_000);

        String summary = body(get("/api/v1/cod/summary"));
        assertThat(JsonPath.<String>read(summary, "$[0].provider")).isEqualTo("MOCK");
        assertThat(number(summary, "$[0].unsettledCount")).isOne();
        assertThat(number(summary, "$[0].unsettledExpected")).isEqualTo(d3.expectedPayout());
        assertThat(number(summary, "$[0].openSettlementCount")).isOne();
        long shortfall = d1.expectedPayout() + d2.expectedPayout() - 1_000;
        assertThat(number(summary, "$[0].openSettlementShortfall")).isEqualTo(shortfall);
        assertThat(number(summary, "$[0].outstanding")).isEqualTo(d3.expectedPayout() + shortfall);

        String list = body(get("/api/v1/cod/settlements?status=PARTIAL"));
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isOne();
        assertThat(JsonPath.<Integer>read(list, "$.content[0].itemCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(body(get("/api/v1/cod/settlements?status=SETTLED")), "$.totalElements")).isZero();
    }

    // ---- helpers ------------------------------------------------------------------------

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder fees(String shipmentId, String json) {
        return patch("/api/v1/cod/shipments/{id}/fees", shipmentId).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private String body(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", owner.bearer())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static long payoutOf(String page, String shipmentId) {
        List<Number> values = JsonPath.read(page, "$.content[?(@.shipmentId == '" + shipmentId + "')].expectedPayout");
        return values.get(0).longValue();
    }

    private static long number(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    private Document shipment(String id) {
        return mongoTemplate.findById(new ObjectId(id), Document.class, "shipments");
    }

    interface Task<T> {
        T run(int index) throws Exception;
    }

    private static <T> List<T> runInParallel(int count, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                Callable<T> callable = () -> {
                    start.await();
                    return task.run(index);
                };
                futures.add(pool.submit(callable));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
