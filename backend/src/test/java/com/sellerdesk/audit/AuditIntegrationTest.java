package com.sellerdesk.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.audit.repository.AuditLogRepository;
import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.http.MediaType;

/**
 * Integration tests for {@code com.sellerdesk.audit} against real MongoDB
 * (docs/modules/AUDIT.md §11).
 */
class AuditIntegrationTest extends MongoIntegrationTestBase {

    @Autowired
    private AppProperties appProperties;

    private TestOwner owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("audit");
    }

    @Test
    void archivingExpenseWritesAsyncAuditEntryWithoutIp() throws Exception {
        String createBody = mockMvc.perform(post("/api/v1/expenses")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"%s\",\"category\":\"ADS\",\"amount\":5000,\"expenseDate\":\"2026-12-01\"}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String expenseId = JsonPath.read(createBody, "$.id");

        mockMvc.perform(post("/api/v1/expenses/{id}/archive", expenseId)
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk());

        String listJson = awaitAuditList("action=EXPENSE_ARCHIVED");
        assertThat(JsonPath.<Integer>read(listJson, "$.totalElements")).isEqualTo(1);
        assertThat(JsonPath.<String>read(listJson, "$.content[0].action")).isEqualTo("EXPENSE_ARCHIVED");
        assertThat(JsonPath.<String>read(listJson, "$.content[0].targetType")).isEqualTo("EXPENSE");
        assertThat(JsonPath.<String>read(listJson, "$.content[0].targetId")).isEqualTo(expenseId);
        assertThat(JsonPath.<String>read(listJson, "$.content[0].actorId")).isEqualTo(owner.userId());
        assertThat(JsonPath.<String>read(listJson, "$.content[0].actorName")).isEqualTo("audit Owner");
        assertThat(listJson).doesNotContain("\"ip\"");

        Document stored = mongoTemplate.getCollection("audit_logs")
                .find(new Document("action", "EXPENSE_ARCHIVED")).first();
        assertThat(stored).isNotNull();
        Instant createdAt = stored.getDate("createdAt").toInstant();
        Instant expiresAt = stored.getDate("expiresAt").toInstant();
        assertThat(expiresAt).isEqualTo(createdAt.plus(appProperties.audit().retention()));
    }

    @Test
    void failedOperationLeavesNoAuditEntry() throws Exception {
        String missingId = new ObjectId().toHexString();
        mockMvc.perform(post("/api/v1/expenses/{id}/archive", missingId)
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isNotFound());

        // Give async executor a brief moment if anything were queued mistakenly.
        Thread.sleep(200);
        assertThat(mongoTemplate.getCollection("audit_logs").countDocuments()).isZero();
    }

    @Test
    void ttlIndexExistsWithZeroSeconds() {
        List<IndexInfo> indexes = mongoTemplate.indexOps("audit_logs").getIndexInfo();
        IndexInfo ttl = indexes.stream()
                .filter(i -> i.getIndexFields().stream().anyMatch(f -> "expiresAt".equals(f.getKey())))
                .findFirst()
                .orElse(null);
        assertThat(ttl).isNotNull();
        assertThat(ttl.getExpireAfter()).isPresent();
        assertThat(ttl.getExpireAfter().get().getSeconds()).isZero();
    }

    @Test
    void repositoryIsStrictlyAppendOnly() {
        List<String> methodNames = Arrays.stream(AuditLogRepository.class.getDeclaredMethods())
                .map(Method::getName)
                .toList();
        assertThat(methodNames).containsOnly("insert", "search");
    }

    @Test
    void ownerOnlyAccess() throws Exception {
        mockMvc.perform(get("/api/v1/audit-logs").header("Authorization", owner.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/audit-logs/actions").header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.action=='EXPENSE_ARCHIVED')]").exists());

        for (Role staffRole : List.of(Role.MODERATOR, Role.PACKER, Role.ACCOUNTANT)) {
            String bearer = bearerForStaff(owner.shopId(), staffRole);
            mockMvc.perform(get("/api/v1/audit-logs").header("Authorization", bearer))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mockMvc.perform(get("/api/v1/audit-logs/actions").header("Authorization", bearer))
                    .andExpect(status().isForbidden());
        }

        String admin = bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of());
        mockMvc.perform(get("/api/v1/audit-logs").header("Authorization", admin))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/audit-logs"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidRangeAndActionReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/audit-logs?action=NOT_AN_ACTION").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/api/v1/audit-logs?action=" + AuditAction.PLATFORM_SHOP_SUSPENDED.name())
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/api/v1/audit-logs?from=2026-12-01").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
    }

    private String awaitAuditList(String query) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000;
        while (true) {
            String json = mockMvc.perform(get("/api/v1/audit-logs?" + query)
                            .header("Authorization", owner.bearer()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            int total = JsonPath.read(json, "$.totalElements");
            if (total > 0 || System.currentTimeMillis() >= deadline) {
                return json;
            }
            Thread.sleep(50);
        }
    }
}
