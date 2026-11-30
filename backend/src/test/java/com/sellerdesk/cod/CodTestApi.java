package com.sellerdesk.cod;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.common.model.DeliveryZone;
import com.sellerdesk.courier.CourierTestApi;
import com.sellerdesk.courier.provider.mock.MockFees;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Helpers for COD integration tests: finished mock parcels with the mock's fees (inside Dhaka:
 * ৳60 charge, 1 % COD fee, ৳60 return fee), and the settlement endpoints.
 */
public final class CodTestApi {

    /** A finished parcel: its shipment id and the payout the server should compute. */
    public record Parcel(String shipmentId, String orderId, long codAmount, long expectedPayout) {
    }

    private final MockMvc mockMvc;
    private final CourierTestApi courier;

    public CodTestApi(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
        this.courier = new CourierTestApi(mockMvc);
    }

    /** A packed order, booked, picked up and delivered with the mock's fees in the webhook. */
    public Parcel delivered(String bearer, String sku) throws Exception {
        return delivered(bearer, sku, 2);
    }

    /** Like {@link #delivered(String, String)} with {@code quantity} units of the ৳10 test variant. */
    public Parcel delivered(String bearer, String sku, int quantity) throws Exception {
        Booked b = booked(bearer, sku, quantity);
        long charge = MockFees.courierCharge(DeliveryZone.INSIDE_DHAKA);
        long codFee = MockFees.codFee(b.codAmount);
        courier.webhook(CourierTestApi.webhookJson(UUID.randomUUID().toString(), b.consignment, "delivered",
                ",\"collectedAmount\":%d,\"courierCharge\":%d,\"codFee\":%d".formatted(b.codAmount, charge, codFee)))
                .andExpect(status().isOk());
        return new Parcel(b.shipmentId, b.orderId, b.codAmount, b.codAmount - charge - codFee);
    }

    /** Delivered, but the courier reported no fees: it needs a manual entry. */
    public Parcel deliveredWithoutFees(String bearer, String sku) throws Exception {
        Booked b = booked(bearer, sku);
        courier.webhook(CourierTestApi.webhookJson(UUID.randomUUID().toString(), b.consignment, "delivered",
                ",\"collectedAmount\":%d".formatted(b.codAmount))).andExpect(status().isOk());
        return new Parcel(b.shipmentId, b.orderId, b.codAmount, 0);
    }

    /** Picked up, then returned with the mock's return fee. */
    public Parcel returned(String bearer, String sku) throws Exception {
        Booked b = booked(bearer, sku);
        long fee = MockFees.returnFee(DeliveryZone.INSIDE_DHAKA);
        courier.webhook(CourierTestApi.webhookJson(UUID.randomUUID().toString(), b.consignment, "returned",
                ",\"returnFee\":%d".formatted(fee))).andExpect(status().isOk());
        return new Parcel(b.shipmentId, b.orderId, b.codAmount, -fee);
    }

    private record Booked(String shipmentId, String orderId, String consignment, long codAmount) {
    }

    private Booked booked(String bearer, String sku) throws Exception {
        return booked(bearer, sku, 2);
    }

    private Booked booked(String bearer, String sku, int quantity) throws Exception {
        String orderId = courier.packedOrder(bearer, sku, quantity)[1];
        String shipment = courier.sendOk(bearer, orderId);
        String consignment = CourierTestApi.consignmentId(shipment);
        courier.webhook(consignment, "picked_up").andExpect(status().isOk());
        long cod = ((Number) JsonPath.read(shipment, "$.codAmount")).longValue();
        return new Booked(CourierTestApi.id(shipment), orderId, consignment, cod);
    }

    // ---- Settlements ---------------------------------------------------------------------

    public static MockHttpServletRequestBuilder createRequest(String requestId, List<String> shipmentIds, String extra) {
        String ids = String.join(",", shipmentIds.stream().map(id -> "\"" + id + "\"").toList());
        return post("/api/v1/cod/settlements").contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"%s\",\"provider\":\"MOCK\",\"shipmentIds\":[%s]%s}".formatted(requestId, ids, extra));
    }

    public ResultActions create(String bearer, String... shipmentIds) throws Exception {
        return mockMvc.perform(createRequest(UUID.randomUUID().toString(), List.of(shipmentIds), "").header("Authorization", bearer));
    }

    /** Creates (expects 201) and returns the settlement JSON. */
    public String createOk(String bearer, String... shipmentIds) throws Exception {
        return create(bearer, shipmentIds).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    public static MockHttpServletRequestBuilder paymentRequest(String settlementId, String requestId, long amount) {
        return post("/api/v1/cod/settlements/{id}/payments", settlementId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"%s\",\"amount\":%d,\"receivedAt\":\"2026-11-28T10:00:00Z\",\"method\":\"BKASH\",\"reference\":\"TRX9\"}"
                        .formatted(requestId, amount));
    }

    public ResultActions pay(String bearer, String settlementId, long amount) throws Exception {
        return mockMvc.perform(paymentRequest(settlementId, UUID.randomUUID().toString(), amount).header("Authorization", bearer));
    }

    public static MockHttpServletRequestBuilder reasonRequest(String settlementId, String action, String reason) {
        return post("/api/v1/cod/settlements/{id}/" + action, settlementId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"%s\"}".formatted(reason));
    }

    public static String id(String json) {
        return JsonPath.read(json, "$.id");
    }
}
