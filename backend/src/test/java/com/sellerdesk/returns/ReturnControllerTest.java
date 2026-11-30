package com.sellerdesk.returns;

import static com.sellerdesk.returns.ReturnTestApi.condition;
import static com.sellerdesk.returns.ReturnTestApi.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The HTTP layer of {@code ReturnController}: every endpoint checks its own permission
 * (docs/modules/RETURNS.md §6). Missing it → {@code 403} and nothing changes; an unknown id → 404.
 */
class ReturnControllerTest extends MongoIntegrationTestBase {

    private TestOwner owner;
    private String variantId;
    private String orderId;
    private String returnId;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("returns-http");
        ReturnTestApi api = new ReturnTestApi(mockMvc);
        variantId = api.variantWithStock(owner.bearer(), "RH-1", 10);
        orderId = api.orderIn(owner.bearer(), "DELIVERED", line(variantId, 3));
        returnId = api.createOk(owner.bearer(), orderId, line(variantId, 1));
    }

    /** Each endpoint with a valid body, and the permissions it needs. */
    private Map<Set<Permission>, List<Supplier<MockHttpServletRequestBuilder>>> endpoints() {
        return Map.of(
                Set.of(Permission.RETURN_VIEW), List.of(() -> get("/api/v1/returns"),
                        () -> get("/api/v1/returns/{id}", returnId)),
                Set.of(Permission.RETURN_VIEW, Permission.ORDER_VIEW), List.of(
                        () -> get("/api/v1/orders/{id}/returns", orderId)),
                Set.of(Permission.RETURN_MANAGE), List.of(
                        () -> ReturnTestApi.createRequest(orderId, line(variantId, 1)),
                        () -> ReturnTestApi.receiveRequest(returnId, condition(variantId, 1, 0)),
                        () -> ReturnTestApi.closeRequest(returnId, "{\"returnShippingLoss\":0}"),
                        () -> patch("/api/v1/returns/{id}", returnId).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"notes\":\"checked\",\"version\":0}")));
    }

    @Test
    void everyEndpointIs403WithoutItsPermissionAndNothingChanges() throws Exception {
        Document returnBefore = returnDocument();
        Document orderBefore = mongoTemplate.findById(new ObjectId(orderId), Document.class, "orders");
        for (var entry : endpoints().entrySet()) {
            for (Permission missing : entry.getKey()) {
                EnumSet<Permission> allButOne = EnumSet.allOf(Permission.class);
                allButOne.remove(missing);
                String bearer = bearerForStaff(owner.shopId(), Role.MODERATOR, allButOne);
                for (Supplier<MockHttpServletRequestBuilder> request : entry.getValue()) {
                    mockMvc.perform(request.get().header("Authorization", bearer))
                            .andExpect(status().isForbidden())
                            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
                }
            }
        }
        assertThat(returnDocument()).isEqualTo(returnBefore);
        assertThat(mongoTemplate.findById(new ObjectId(orderId), Document.class, "orders")).isEqualTo(orderBefore);
        assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
    }

    @Test
    void thePermissionsAloneAreEnoughToPassTheCheck() throws Exception {
        for (var entry : endpoints().entrySet()) {
            String bearer = bearerForStaff(owner.shopId(), Role.MODERATOR, entry.getKey());
            for (Supplier<MockHttpServletRequestBuilder> request : entry.getValue()) {
                int status = mockMvc.perform(request.get().header("Authorization", bearer)).andReturn().getResponse().getStatus();
                assertThat(status).as(entry.getKey().toString()).isIn(200, 201, 409);
            }
        }
    }

    @Test
    void roleDefaults() throws Exception {
        String packer = bearerForStaff(owner.shopId(), Role.PACKER);
        String accountant = bearerForStaff(owner.shopId(), Role.ACCOUNTANT);

        // Accountants see returns but do not handle parcels.
        mockMvc.perform(get("/api/v1/returns/{id}", returnId).header("Authorization", accountant)).andExpect(status().isOk());
        mockMvc.perform(ReturnTestApi.receiveRequest(returnId, condition(variantId, 1, 0)).header("Authorization", accountant))
                .andExpect(status().isForbidden());
        // Packers open the parcels.
        mockMvc.perform(ReturnTestApi.receiveRequest(returnId, condition(variantId, 1, 0)).header("Authorization", packer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECEIVED"));
    }

    @Test
    void platformAdminAndAnonymousAreRefused() throws Exception {
        String admin = bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of());
        mockMvc.perform(get("/api/v1/returns").header("Authorization", admin)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/returns")).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownOrMalformedIdsAre404() throws Exception {
        for (String id : List.of(new ObjectId().toHexString(), "not-an-id")) {
            mockMvc.perform(get("/api/v1/returns/{id}", id).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            mockMvc.perform(ReturnTestApi.receiveRequest(id, condition(variantId, 1, 0)).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(ReturnTestApi.closeRequest(id, "{}").header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/orders/{id}/returns", id).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void validation() throws Exception {
        String bearer = owner.bearer();
        String requestId = java.util.UUID.randomUUID().toString();
        for (String bad : List.of(
                "{\"requestId\":\"%s\",\"reason\":\"WRONG_ITEM\",\"items\":[]}".formatted(requestId),
                "{\"requestId\":\"nope\",\"reason\":\"WRONG_ITEM\",\"items\":[%s]}".formatted(line(variantId, 1)),
                "{\"requestId\":\"%s\",\"items\":[%s]}".formatted(requestId, line(variantId, 1)),
                "{\"requestId\":\"%s\",\"reason\":\"WRONG_ITEM\",\"items\":[%s]}".formatted(requestId, line(variantId, 0)),
                ReturnTestApi.createJson(requestId, "WRONG_ITEM", ",\"returnShippingLoss\":-1", line(variantId, 1)),
                ReturnTestApi.createJson(requestId, "WRONG_ITEM", "", line(variantId, 1), line(variantId, 1)))) {
            mockMvc.perform(ReturnTestApi.createRawRequest(orderId, bad).header("Authorization", bearer))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        // Unknown enum and decimals cannot be read at all.
        mockMvc.perform(ReturnTestApi.createRawRequest(orderId, ReturnTestApi.createJson(requestId, "LOST", "", line(variantId, 1)))
                        .header("Authorization", bearer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mockMvc.perform(ReturnTestApi.receiveRequest(returnId, condition(variantId, -1, 0)).header("Authorization", bearer))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/returns?size=500").header("Authorization", bearer)).andExpect(status().isBadRequest());
        assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
    }

    private Document returnDocument() {
        return mongoTemplate.findById(new ObjectId(returnId), Document.class, "returns");
    }
}
