package com.sellerdesk.returns;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.inventory.InventoryTestApi;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Small helpers to call the returns API in integration tests. */
public final class ReturnTestApi {

    private final MockMvc mockMvc;

    public ReturnTestApi(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /** A new product with {@code stock} units on hand; returns its variant id. */
    public String variantWithStock(String bearer, String sku, int stock) throws Exception {
        String variantId = ProductTestApi.variantId(new ProductTestApi(mockMvc).createOk(bearer, "Return Tee " + sku, sku), 0);
        new InventoryTestApi(mockMvc).restockOk(bearer, variantId, stock);
        return variantId;
    }

    /** An order with these item lines, moved to {@code status} by hand (no courier); returns its id. */
    public String orderIn(String bearer, String status, String... lines) throws Exception {
        OrderTestApi orders = new OrderTestApi(mockMvc);
        String orderId = OrderTestApi.id(orders.createOk(bearer, OrderTestApi.orderJson(lines)));
        for (String step : OrderTestApi.pathTo(status)) {
            orders.actionOk(bearer, orderId, step);
        }
        return orderId;
    }

    /** {@code {"variantId":"...","quantity":2}}. */
    public static String line(String variantId, int quantity) {
        return OrderTestApi.line(variantId, quantity);
    }

    /** {@code {"variantId":"...","restockable":1,"damaged":0}}. */
    public static String condition(String variantId, int restockable, int damaged) {
        return "{\"variantId\":\"%s\",\"restockable\":%d,\"damaged\":%d}".formatted(variantId, restockable, damaged);
    }

    public static String createJson(String requestId, String reason, String extra, String... lines) {
        return "{\"requestId\":\"%s\",\"reason\":\"%s\",\"items\":[%s]%s}".formatted(requestId, reason,
                String.join(",", lines), extra);
    }

    /**
     * A create request with this exact JSON body. Named differently from {@link #createRequest(String, String...)}
     * on purpose: with the same name, {@code createRequest(orderId, line(...))} would pick this
     * one-String method and send a bare item line as the body.
     */
    public static MockHttpServletRequestBuilder createRawRequest(String orderId, String json) {
        return post("/api/v1/orders/{id}/returns", orderId).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    /** A WRONG_ITEM return with a fresh requestId. */
    public static MockHttpServletRequestBuilder createRequest(String orderId, String... lines) {
        return createRawRequest(orderId, createJson(UUID.randomUUID().toString(), "WRONG_ITEM", "", lines));
    }

    public ResultActions create(String bearer, String orderId, String... lines) throws Exception {
        return mockMvc.perform(createRequest(orderId, lines).header("Authorization", bearer));
    }

    /** Creates the return (expects 201) and returns its id. */
    public String createOk(String bearer, String orderId, String... lines) throws Exception {
        return id(create(bearer, orderId, lines).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    public static MockHttpServletRequestBuilder receiveRequest(String returnId, String... conditions) {
        return post("/api/v1/returns/{id}/receive", returnId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[%s]}".formatted(String.join(",", conditions)));
    }

    public ResultActions receive(String bearer, String returnId, String... conditions) throws Exception {
        return mockMvc.perform(receiveRequest(returnId, conditions).header("Authorization", bearer));
    }

    public static MockHttpServletRequestBuilder closeRequest(String returnId, String json) {
        return post("/api/v1/returns/{id}/close", returnId).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    public String fetch(String bearer, String returnId) throws Exception {
        return mockMvc.perform(get("/api/v1/returns/{id}", returnId).header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    /** {@code GET /orders/{id}/returns} → the ids, newest first. */
    public List<String> idsOfOrder(String bearer, String orderId) throws Exception {
        String json = mockMvc.perform(get("/api/v1/orders/{id}/returns", orderId).header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$[*].id");
    }

    public static String id(String json) {
        return JsonPath.read(json, "$.id");
    }
}
