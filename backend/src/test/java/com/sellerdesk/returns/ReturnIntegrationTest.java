package com.sellerdesk.returns;

import static com.sellerdesk.returns.ReturnTestApi.condition;
import static com.sellerdesk.returns.ReturnTestApi.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.courier.CourierTestApi;
import com.sellerdesk.courier.provider.mock.MockCourierProvider;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.returns.service.ReturnJobs;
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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;

/**
 * The Returns module against a real MongoDB (docs/modules/RETURNS.md §9): the courier trigger,
 * partial and full returns, receive (only restockable units back on the shelf, exactly once),
 * over-return protection, and the counters.
 */
class ReturnIntegrationTest extends MongoIntegrationTestBase {

    @Autowired
    private MockCourierProvider mockCourier;

    @Autowired
    private ReturnJobs returnJobs;

    private ReturnTestApi api;
    private OrderTestApi orders;
    private TestOwner owner;

    @BeforeEach
    void setUp() throws Exception {
        mockCourier.reset();
        api = new ReturnTestApi(mockMvc);
        orders = new OrderTestApi(mockMvc);
        owner = createVerifiedOwner("returns");
    }

    // ==== Courier trigger (after-commit event) ===========================================

    @Nested
    class CourierReturned {

        private CourierTestApi courier;
        private String variantId;
        private String orderId;
        private String consignment;

        @BeforeEach
        void aShippedCourierParcel() throws Exception {
            courier = new CourierTestApi(mockMvc);
            String[] packed = courier.packedOrder(owner.bearer(), "RT-C1"); // 2 units of stock 10
            variantId = packed[0];
            orderId = packed[1];
            consignment = CourierTestApi.consignmentId(courier.sendOk(owner.bearer(), orderId));
            courier.webhook(consignment, "picked_up").andExpect(status().isOk());
            assertThat(stock(variantId)).isEqualTo(List.of(8, 0, 8));
        }

        @Test
        void returnedShipmentCreatesAnExpectedReturnAndTheFullFlowRestocksOnlyRestockableUnits() throws Exception {
            courier.webhook(consignment, "returned").andExpect(status().isOk());

            // The order is RETURNED at once and counted on the customer; stock waits for the parcel.
            assertThat(OrderTestApi.statusOf(orders.fetch(owner.bearer(), orderId))).isEqualTo("RETURNED");
            assertThat(customerStats().getInteger("returnedOrders")).isOne();
            assertThat(stock(variantId)).isEqualTo(List.of(8, 0, 8));

            List<String> ids = api.idsOfOrder(owner.bearer(), orderId);
            assertThat(ids).hasSize(1);
            String returnId = ids.get(0);
            mockMvc.perform(get("/api/v1/returns/{id}", returnId).header("Authorization", owner.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("EXPECTED"))
                    .andExpect(jsonPath("$.kind").value("RTO"))
                    .andExpect(jsonPath("$.source").value("COURIER"))
                    .andExpect(jsonPath("$.reason").value("CUSTOMER_REFUSED"))
                    .andExpect(jsonPath("$.shipmentId").isNotEmpty())
                    .andExpect(jsonPath("$.items[0].expectedQuantity").value(2))
                    .andExpect(jsonPath("$.createdBy.name").value(org.hamcrest.Matchers.startsWith("Courier (")))
                    .andExpect(jsonPath("$.allowedActions[0]").value("RECEIVE"));

            // One restockable, one damaged: only one unit goes back.
            api.receive(owner.bearer(), returnId, condition(variantId, 1, 1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RECEIVED"))
                    .andExpect(jsonPath("$.items[0].restockableQuantity").value(1))
                    .andExpect(jsonPath("$.items[0].damagedQuantity").value(1))
                    .andExpect(jsonPath("$.items[0].missingQuantity").value(0));
            assertThat(stock(variantId)).isEqualTo(List.of(9, 0, 9));
            List<Document> returnMovements = returnMovements();
            assertThat(returnMovements).singleElement().satisfies(m -> {
                assertThat(m.getInteger("onHandDelta")).isEqualTo(1);
                assertThat(m.get("returnId")).isEqualTo(new ObjectId(returnId));
            });
            mockMvc.perform(get("/api/v1/inventory/movements?returnId=" + returnId).header("Authorization", owner.bearer()))
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].returnId").value(returnId));

            mockMvc.perform(ReturnTestApi.closeRequest(returnId, "{\"returnShippingLoss\":6000}")
                            .header("Authorization", owner.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CLOSED"))
                    .andExpect(jsonPath("$.returnShippingLoss").value(6000))
                    .andExpect(jsonPath("$.allowedActions").isEmpty());
        }

        @Test
        void repeatedEventsAndTheSweepNeverCreateASecondReturn() throws Exception {
            courier.webhook(consignment, "returned").andExpect(status().isOk());
            courier.webhook(consignment, "returned").andExpect(status().isOk()); // same status again

            assertThat(returnJobs.sweepReturnedShipments()).isZero();
            assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
            assertThat(customerStats().getInteger("returnedOrders")).isOne();
        }

        @Test
        void aFailedListenerNeverFailsTheCourierAndTheSweepCreatesTheReturnLater() throws Exception {
            if (!mongoTemplate.collectionExists("returns")) {
                mongoTemplate.createCollection("returns");
            }
            mongoTemplate.executeCommand(new Document("collMod", "returns")
                    .append("validator", new Document("_id", new Document("$exists", false))));
            try {
                courier.webhook(consignment, "returned").andExpect(status().isOk());
            } finally {
                mongoTemplate.executeCommand(new Document("collMod", "returns").append("validator", new Document()));
            }
            // The courier's fact is saved; the return (and with it the order change) was rolled back.
            assertThat(mongoTemplate.findOne(new Query(), Document.class, "shipments").getString("status")).isEqualTo("RETURNED");
            assertThat(mongoTemplate.count(new Query(), "returns")).isZero();
            assertThat(OrderTestApi.statusOf(orders.fetch(owner.bearer(), orderId))).isEqualTo("SHIPPED");

            assertThat(returnJobs.sweepReturnedShipments()).isOne();
            assertThat(api.idsOfOrder(owner.bearer(), orderId)).hasSize(1);
            assertThat(OrderTestApi.statusOf(orders.fetch(owner.bearer(), orderId))).isEqualTo("RETURNED");
            assertThat(customerStats().getInteger("returnedOrders")).isOne();
        }

        @Test
        void manualReturnWhileTheParcelIsWithTheCourierIs409() throws Exception {
            api.create(owner.bearer(), orderId, line(variantId, 1))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SHIPMENT_ACTIVE"));
            assertThat(mongoTemplate.count(new Query(), "returns")).isZero();
        }
    }

    // ==== Manual returns ==================================================================

    @Test
    void partialReturnOfADeliveredOrderClaimsAndRestocksOnlyThoseUnits() throws Exception {
        String a = api.variantWithStock(owner.bearer(), "RT-A", 10);
        String b = api.variantWithStock(owner.bearer(), "RT-B", 10);
        String c = api.variantWithStock(owner.bearer(), "RT-C", 10);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(a, 2), line(b, 1), line(c, 1));

        String first = api.createOk(owner.bearer(), orderId, line(b, 1));
        mockMvc.perform(get("/api/v1/returns/{id}", first).header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.kind").value("AFTER_DELIVERY"))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.items.length()").value(1));
        api.receive(owner.bearer(), first, condition(b, 1, 0)).andExpect(status().isOk());

        assertThat(stock(a)).isEqualTo(List.of(8, 0, 8));
        assertThat(stock(b)).isEqualTo(List.of(10, 0, 10));
        assertThat(stock(c)).isEqualTo(List.of(9, 0, 9));
        String order = orders.fetch(owner.bearer(), orderId);
        assertThat(OrderTestApi.statusOf(order)).isEqualTo("DELIVERED");
        assertThat((List<Integer>) JsonPath.read(order, "$.items[*].returnableQuantity")).containsExactly(2, 0, 1);

        // A second return of another item later works; the customer is counted once per order.
        api.createOk(owner.bearer(), orderId, line(c, 1));
        Document stats = customerStats();
        assertThat(stats.getInteger("returnedAfterDeliveryOrders")).isOne();
        assertThat(stats.getInteger("returnedOrders")).isZero();
        assertThat(stats.getInteger("deliveredOrders")).isOne();
        assertThat(api.idsOfOrder(owner.bearer(), orderId)).hasSize(2);
    }

    @Test
    void fullReturnOfADeliveredOrder() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-F", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 3));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 3));
        api.receive(owner.bearer(), returnId, condition(v, 3, 0)).andExpect(status().isOk());

        assertThat(stock(v)).isEqualTo(List.of(5, 0, 5));
        assertThat((List<Integer>) JsonPath.read(orders.fetch(owner.bearer(), orderId), "$.items[*].returnableQuantity"))
                .containsExactly(0);
        api.create(owner.bearer(), orderId, line(v, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RETURN_QUANTITY_EXCEEDED"));
    }

    @Test
    void damagedUnitsAreRecordedButNeverRestocked() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-D", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 2));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 2));

        String body = api.receive(owner.bearer(), returnId, condition(v, 0, 2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].damagedQuantity").value(2))
                .andReturn().getResponse().getContentAsString();
        long unitPrice = ((Number) JsonPath.read(body, "$.items[0].unitPrice")).longValue();
        assertThat(((Number) JsonPath.read(body, "$.damagedValue")).longValue()).isEqualTo(2 * unitPrice);
        assertThat(stock(v)).isEqualTo(List.of(3, 0, 3));
        assertThat(returnMovements()).isEmpty();
    }

    @Test
    void unitsNotInTheParcelAreMissingAndNotRestocked() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-M", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 3));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 3));
        api.receive(owner.bearer(), returnId, condition(v, 1, 1))
                .andExpect(jsonPath("$.items[0].missingQuantity").value(1));
        assertThat(stock(v)).isEqualTo(List.of(3, 0, 3));
        assertThat(returnMovements()).singleElement().satisfies(m -> assertThat(m.getInteger("onHandDelta")).isOne());
    }

    @Test
    void manualReturnOfAShippedOrderWithoutCourierMakesItReturned() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-S", 5);
        String orderId = api.orderIn(owner.bearer(), "SHIPPED", line(v, 2));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 2));

        assertThat(JsonPath.<String>read(api.fetch(owner.bearer(), returnId), "$.kind")).isEqualTo("RTO");
        assertThat(OrderTestApi.statusOf(orders.fetch(owner.bearer(), orderId))).isEqualTo("RETURNED");
        assertThat(customerStats().getInteger("returnedOrders")).isOne();
        assertThat(customerStats().getInteger("returnedAfterDeliveryOrders")).isZero();
    }

    @Test
    void onlyShippedOrDeliveredOrdersCanHaveAReturnAndOnlyTheirOwnVariants() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-N", 10);
        for (String status : List.of("PENDING", "CONFIRMED", "PACKED", "CANCELLED")) {
            String orderId = api.orderIn(owner.bearer(), status, line(v, 1));
            api.create(owner.bearer(), orderId, line(v, 1))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_RETURNABLE"));
        }
        String delivered = api.orderIn(owner.bearer(), "DELIVERED", line(v, 1));
        String other = api.variantWithStock(owner.bearer(), "RT-O", 1);
        api.create(owner.bearer(), delivered, line(other, 1))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("items[0].variantId"));
        api.create(owner.bearer(), new ObjectId().toHexString(), line(v, 1)).andExpect(status().isNotFound());
        assertThat(mongoTemplate.count(new Query(), "returns")).isZero();
    }

    @Test
    void sameRequestIdReturnsTheFirstReturnAndADifferentBodyIs409() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-R", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 3));
        String requestId = UUID.randomUUID().toString();
        String json = ReturnTestApi.createJson(requestId, "DAMAGED", "", line(v, 1));

        String first = ReturnTestApi.id(mockMvc.perform(ReturnTestApi.createRawRequest(orderId, json).header("Authorization", owner.bearer()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        mockMvc.perform(ReturnTestApi.createRawRequest(orderId, json).header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first));
        mockMvc.perform(ReturnTestApi.createRawRequest(orderId, ReturnTestApi.createJson(requestId, "DAMAGED", "", line(v, 2)))
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REQUEST_ID_REUSED"));
        assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
    }

    @Test
    void reasonOtherNeedsNotes() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-OT", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 1));
        mockMvc.perform(ReturnTestApi.createRawRequest(orderId, ReturnTestApi.createJson(UUID.randomUUID().toString(), "OTHER", "",
                        line(v, 1))).header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("notes"));
    }

    // ==== Double receive ==================================================================

    @Test
    void receivingTwiceRestocksOnce() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-2X", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 2));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 2));

        api.receive(owner.bearer(), returnId, condition(v, 2, 0)).andExpect(status().isOk());
        // The same click again, and even other numbers: nothing changes.
        api.receive(owner.bearer(), returnId, condition(v, 2, 0)).andExpect(status().isOk());
        api.receive(owner.bearer(), returnId, condition(v, 0, 2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].restockableQuantity").value(2));

        assertThat(stock(v)).isEqualTo(List.of(5, 0, 5));
        assertThat(returnMovements()).hasSize(1);
    }

    @Test
    void tenParallelReceivesRestockExactlyOnce() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-PAR", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 2));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 2));

        List<Integer> statuses = runInParallel(10, i -> api.receive(owner.bearer(), returnId, condition(v, 2, 0))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(200);
        assertThat(stock(v)).isEqualTo(List.of(5, 0, 5));
        assertThat(returnMovements()).hasSize(1);
    }

    @Test
    void receiveMustListEveryItemOnceAndNotMoreThanExpected() throws Exception {
        String a = api.variantWithStock(owner.bearer(), "RT-V1", 5);
        String b = api.variantWithStock(owner.bearer(), "RT-V2", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(a, 2), line(b, 1));
        String returnId = api.createOk(owner.bearer(), orderId, line(a, 2), line(b, 1));

        api.receive(owner.bearer(), returnId, condition(a, 2, 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("items"));
        api.receive(owner.bearer(), returnId, condition(a, 2, 1), condition(b, 1, 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("items[0].restockable"));
        api.receive(owner.bearer(), returnId, condition(a, 1, 0), condition(a, 1, 0)).andExpect(status().isBadRequest());
        assertThat(JsonPath.<String>read(api.fetch(owner.bearer(), returnId), "$.status")).isEqualTo("EXPECTED");
        assertThat(returnMovements()).isEmpty();
    }

    // ==== Over-return =====================================================================

    @Test
    void returningMoreThanOrderedIs409AndNamesTheNumbers() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "TSHIRT-M", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 3));
        api.createOk(owner.bearer(), orderId, line(v, 2));

        api.create(owner.bearer(), orderId, line(v, 2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RETURN_QUANTITY_EXCEEDED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("items[0].quantity"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("TSHIRT-M: ordered 3, already returned 2, requested 2"));
        api.create(owner.bearer(), orderId, line(v, 4)).andExpect(status().isConflict());

        assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
        assertThat((List<Integer>) JsonPath.read(orders.fetch(owner.bearer(), orderId), "$.items[*].returnableQuantity"))
                .containsExactly(1);
    }

    @Test
    void twoParallelReturnsCanNeverTogetherExceedTheOrder() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-PO", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 3));

        List<Integer> statuses = runInParallel(2, i -> api.create(owner.bearer(), orderId, line(v, 2))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
        assertThat((List<Integer>) JsonPath.read(orders.fetch(owner.bearer(), orderId), "$.items[*].returnableQuantity"))
                .containsExactly(1);
        assertThat(customerStats().getInteger("returnedAfterDeliveryOrders")).isOne();
    }

    // ==== Close and edit ==================================================================

    @Test
    void closingANeverReceivedReturnNeedsNotesAndALossAndRestocksNothing() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-CL", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 2));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 2));

        mockMvc.perform(ReturnTestApi.closeRequest(returnId, "{\"returnShippingLoss\":0}").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("notes"));
        mockMvc.perform(ReturnTestApi.closeRequest(returnId, "{\"notes\":\"Courier lost it\"}").header("Authorization", owner.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RETURN_LOSS_REQUIRED"));
        mockMvc.perform(ReturnTestApi.closeRequest(returnId, "{\"notes\":\"Courier lost it\",\"returnShippingLoss\":12000}")
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        assertThat(returnMovements()).isEmpty();
        assertThat(stock(v)).isEqualTo(List.of(3, 0, 3));
        // The units stay returned: they cannot be returned a second time.
        api.create(owner.bearer(), orderId, line(v, 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RETURN_QUANTITY_EXCEEDED"));
        // CLOSED is final.
        api.receive(owner.bearer(), returnId, condition(v, 2, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_RETURN_STATUS"));
        mockMvc.perform(patch("/api/v1/returns/{id}", returnId).header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"x\",\"version\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_RETURN_STATUS"));
        assertThat(returnMovements()).isEmpty();
    }

    @Test
    void editChangesOnlyTheFieldsSentAndChecksTheVersion() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-ED", 5);
        String orderId = api.orderIn(owner.bearer(), "DELIVERED", line(v, 1));
        String returnId = api.createOk(owner.bearer(), orderId, line(v, 1));

        mockMvc.perform(patch("/api/v1/returns/{id}", returnId).header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"DAMAGED\",\"returnShippingLoss\":5000,\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("DAMAGED"))
                .andExpect(jsonPath("$.returnShippingLoss").value(5000))
                .andExpect(jsonPath("$.version").value(1));
        mockMvc.perform(patch("/api/v1/returns/{id}", returnId).header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"late\",\"version\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    // ==== Old one-step return endpoint and lists ==========================================

    @Test
    void oldReturnEndpointStoresOneReceivedReturnWithTheSameStockResult() throws Exception {
        String good = api.variantWithStock(owner.bearer(), "RT-OG", 5);
        String damaged = api.variantWithStock(owner.bearer(), "RT-OD", 5);
        String orderId = api.orderIn(owner.bearer(), "SHIPPED", line(good, 2), line(damaged, 1));

        mockMvc.perform(OrderTestApi.actionRequest(orderId, "return").header("Authorization", owner.bearer())
                        .content("{\"reason\":\"Refused\",\"items\":[{\"variantId\":\"%s\",\"restock\":false}]}".formatted(damaged)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));

        assertThat(stock(good)).isEqualTo(List.of(5, 0, 5));
        assertThat(stock(damaged)).isEqualTo(List.of(4, 0, 4));
        List<String> ids = api.idsOfOrder(owner.bearer(), orderId);
        assertThat(ids).hasSize(1);
        String body = api.fetch(owner.bearer(), ids.get(0));
        assertThat(JsonPath.<String>read(body, "$.status")).isEqualTo("RECEIVED");
        assertThat(JsonPath.<String>read(body, "$.notes")).isEqualTo("Refused");
        assertThat(returnMovements()).hasSize(1);

        // Again: already RETURNED → 200, nothing new.
        orders.actionOk(owner.bearer(), orderId, "return");
        assertThat(api.idsOfOrder(owner.bearer(), orderId)).hasSize(1);
        assertThat(returnMovements()).hasSize(1);
    }

    @Test
    void listFiltersByStatusReasonAndOrderNumber() throws Exception {
        String v = api.variantWithStock(owner.bearer(), "RT-L", 10);
        String first = api.orderIn(owner.bearer(), "DELIVERED", line(v, 1));
        String second = api.orderIn(owner.bearer(), "DELIVERED", line(v, 1));
        String r1 = api.createOk(owner.bearer(), first, line(v, 1));
        String r2 = api.createOk(owner.bearer(), second, line(v, 1));
        api.receive(owner.bearer(), r2, condition(v, 1, 0)).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/returns").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(r2));
        mockMvc.perform(get("/api/v1/returns?status=EXPECTED").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(r1));
        mockMvc.perform(get("/api/v1/returns?q=SD-1&reason=WRONG_ITEM&kind=AFTER_DELIVERY").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].orderNumber").value("SD-1"));
        mockMvc.perform(get("/api/v1/returns?status=LOST").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
    }

    // ---- helpers ------------------------------------------------------------------------

    private List<Integer> stock(String variantId) {
        Document product = mongoTemplate.findOne(new Query(Criteria.where("variants.variantId").is(new ObjectId(variantId))),
                Document.class, "products");
        Document variant = product.getList("variants", Document.class).stream()
                .filter(x -> x.get("variantId").equals(new ObjectId(variantId))).findFirst().orElseThrow();
        Document s = variant.get("stock", Document.class);
        return List.of(s.getInteger("onHand"), s.getInteger("reserved"), s.getInteger("available"));
    }

    private List<Document> returnMovements() {
        return mongoTemplate.find(new Query(Criteria.where("type").is("RETURN")), Document.class, "stock_movements");
    }

    private Document customerStats() {
        return mongoTemplate.findOne(new Query(), Document.class, "customers").get("stats", Document.class);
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
