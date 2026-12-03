package com.sellerdesk.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.inventory.InventoryTestApi;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;

/**
 * Integration tests for {@code com.sellerdesk.customer} risk scoring, flags, and order enforcement
 * against real MongoDB (docs/modules/RISK.md §9).
 */
class RiskIntegrationTest extends MongoIntegrationTestBase {

    private TestOwner owner;
    private String variantId;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("risk");
        String product = new ProductTestApi(mockMvc).createOk(owner.bearer(), "Risk Tee", "RISK-1");
        variantId = ProductTestApi.variantId(product, 0);
        new InventoryTestApi(mockMvc).restockOk(owner.bearer(), variantId, 20);
    }

    @Test
    void orderCreateStoresRiskSnapshotAndCustomerRiskWorks() throws Exception {
        String orderBody = orderForPhone("01711112222", 0);
        String orderJson = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riskSnapshot.score").value(10)) // NEW_CUSTOMER
                .andExpect(jsonPath("$.riskSnapshot.level").value("LOW"))
                .andExpect(jsonPath("$.riskSnapshot.reasons[0].code").value("NEW_CUSTOMER"))
                .andReturn().getResponse().getContentAsString();
        String customerId = JsonPath.read(orderJson, "$.customer.id");

        mockMvc.perform(get("/api/v1/customers/{id}/risk", customerId)
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(10))
                .andExpect(jsonPath("$.flag").value("NONE"));

        // Unknown phone on preview returns new-customer score, not 404.
        mockMvc.perform(post("/api/v1/risk/preview")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"01899998888\",\"codAmount\":600000,\"advancePaid\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(35)) // NEW_CUSTOMER(10) + HIGH_COD(15) + NO_ADVANCE_HIGH_COD(10)
                .andExpect(jsonPath("$.level").value("MEDIUM"));
    }

    @Test
    void requireAdvanceAndBlockedFlagsAreEnforcedAtOrderCreate() throws Exception {
        String custJson = mockMvc.perform(post("/api/v1/customers")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Flagged\",\"phone\":\"01722223333\",\"tags\":[],\"addresses\":[]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String customerId = JsonPath.read(custJson, "$.id");

        // Owner sets REQUIRE_ADVANCE
        mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", customerId)
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flag\":\"REQUIRE_ADVANCE\",\"reason\":\"Two prior RTOs\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskFlag.flag").value("REQUIRE_ADVANCE"))
                .andExpect(jsonPath("$.riskFlag.reason").value("Two prior RTOs"));

        // Order without enough advance (deliveryCharge defaults to 6000 poisha inside Dhaka) -> 409
        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderForPhone("01722223333", 0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RISK_ADVANCE_REQUIRED"));
        assertThat(mongoTemplate.count(new Query(), "orders")).isZero();

        // Order with advance >= deliveryCharge (6000) -> 201
        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderForPhone("01722223333", 6000)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riskSnapshot.flag").value("REQUIRE_ADVANCE"))
                .andExpect(jsonPath("$.riskSnapshot.level").value("HIGH"));

        // Owner sets BLOCKED
        mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", customerId)
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flag\":\"BLOCKED\",\"reason\":\"Fake address\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskFlag.flag").value("BLOCKED"));

        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderForPhone("01722223333", 0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RISK_CUSTOMER_BLOCKED"));
        assertThat(mongoTemplate.count(new Query(), "orders")).isOne();

        // Verify audit entries were written for flag changes.
        long deadline = System.currentTimeMillis() + 5_000;
        while (mongoTemplate.getCollection("audit_logs")
                .countDocuments(new Document("action", "CUSTOMER_RISK_FLAG_SET")) < 2
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertThat(mongoTemplate.getCollection("audit_logs")
                .countDocuments(new Document("action", "CUSTOMER_RISK_FLAG_SET"))).isEqualTo(2);

        // Clear flag -> NONE
        mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", customerId)
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flag\":\"NONE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskFlag").doesNotExist());
    }

    @Test
    void flagPermissionsAndValidation() throws Exception {
        String custJson = mockMvc.perform(post("/api/v1/customers")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Perm\",\"phone\":\"01733334444\",\"tags\":[],\"addresses\":[]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String customerId = JsonPath.read(custJson, "$.id");

        for (Role r : List.of(Role.MODERATOR, Role.PACKER, Role.ACCOUNTANT)) {
            mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", customerId)
                            .header("Authorization", bearerForStaff(owner.shopId(), r))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"flag\":\"BLOCKED\",\"reason\":\"Staff attempt\"}"))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", customerId)
                        .header("Authorization", bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flag\":\"BLOCKED\",\"reason\":\"Admin\"}"))
                .andExpect(status().isForbidden());

        // Missing reason for non-NONE flag -> 400
        mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", customerId)
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flag\":\"BLOCKED\",\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // Preview without customerId and phone -> 400
        mockMvc.perform(post("/api/v1/risk/preview")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codAmount\":1000,\"advancePaid\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void orderRiskIndexesExist() {
        List<IndexInfo> indexes = mongoTemplate.indexOps("orders").getIndexInfo();
        assertThat(indexes.stream().map(IndexInfo::getName))
                .contains("shopId_customerId_status", "shopId_customerId_returnedAt");
    }

    private String orderForPhone(String phone, long advancePaid) {
        return """
                {
                  "requestId": "%s",
                  "customer": {
                    "name": "Buyer",
                    "phone": "%s",
                    "address": {
                      "line": "House 1",
                      "district": "Dhaka",
                      "zone": "INSIDE_DHAKA"
                    }
                  },
                  "items": [%s],
                  "advancePaid": %d,
                  "source": "MESSENGER"
                }
                """.formatted(UUID.randomUUID(), phone, OrderTestApi.line(variantId, 1), advancePaid);
    }
}
