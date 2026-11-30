package com.sellerdesk.expense;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The expense book's HTTP API against a real MongoDB (docs/modules/PROFIT.md §7.1, §9.3). */
class ExpenseIntegrationTest extends MongoIntegrationTestBase {

    private TestOwner owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("expense");
    }

    static String json(String requestId, String category, Object amount, String date, String note) {
        return "{\"requestId\":\"%s\",\"category\":\"%s\",\"amount\":%s,\"expenseDate\":\"%s\"%s}".formatted(requestId,
                category, amount, date, note == null ? "" : ",\"note\":\"" + note + "\"");
    }

    static MockHttpServletRequestBuilder createRequest(String body) {
        return post("/api/v1/expenses").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions create(String bearer, String body) throws Exception {
        return mockMvc.perform(createRequest(body).header("Authorization", bearer));
    }

    private String createOk(String category, long amount, String date) throws Exception {
        return JsonPath.read(create(owner.bearer(), json(UUID.randomUUID().toString(), category, amount, date, null))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void createIsIdempotentAndStoresDhakaMidnight() throws Exception {
        String requestId = UUID.randomUUID().toString();
        String body = json(requestId, "ADS", 30_000, "2026-11-15", "Boost post");
        String id = JsonPath.read(create(owner.bearer(), body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.category").value("ADS"))
                .andExpect(jsonPath("$.amount").value(30_000))
                .andExpect(jsonPath("$.expenseDate").value("2026-11-15"))
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.createdByName").value("expense Owner"))
                .andReturn().getResponse().getContentAsString(), "$.id");

        create(owner.bearer(), body).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        create(owner.bearer(), json(requestId, "ADS", 31_000, "2026-11-15", "Boost post"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_ID_REUSED"));

        Document stored = mongoTemplate.findById(new ObjectId(id), Document.class, "expenses");
        assertThat(stored.get("shopId")).isEqualTo(new ObjectId(owner.shopId()));
        assertThat(stored.getDate("expenseDate").toInstant()).isEqualTo(Instant.parse("2026-11-14T18:00:00Z"));
        assertThat(mongoTemplate.count(new Query(), "expenses")).isOne();
    }

    @Test
    void validation() throws Exception {
        String tomorrow = LocalDate.now(ZoneId.of("Asia/Dhaka")).plusDays(1).toString();
        for (String bad : List.of(
                json("nope", "ADS", 100, "2026-11-01", null),
                json(UUID.randomUUID().toString(), "ADS", 0, "2026-11-01", null),
                json(UUID.randomUUID().toString(), "ADS", 1_000_000_001L, "2026-11-01", null),
                json(UUID.randomUUID().toString(), "ADS", 100, tomorrow, null),
                json(UUID.randomUUID().toString(), "ADS", 100, "2019-12-31", null),
                json(UUID.randomUUID().toString(), "ADS", 100, "01/11/2026", null),
                json(UUID.randomUUID().toString(), "OTHER", 100, "2026-11-01", null),
                json(UUID.randomUUID().toString(), "ADS", 100, "2026-11-01", "x".repeat(501)))) {
            create(owner.bearer(), bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        // Unknown category and decimal amounts cannot be read at all.
        create(owner.bearer(), json(UUID.randomUUID().toString(), "FOOD", 100, "2026-11-01", null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        create(owner.bearer(), json(UUID.randomUUID().toString(), "ADS", "10.5", "2026-11-01", null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        assertThat(mongoTemplate.count(new Query(), "expenses")).isZero();
    }

    @Test
    void listFiltersSortsAndSums() throws Exception {
        String ads = createOk("ADS", 30_000, "2026-11-01");
        String rent = createOk("RENT", 20_000, "2026-11-30");
        String old = createOk("UTILITIES", 10_000, "2026-10-31");
        String archived = createOk("SALARY", 50_000, "2026-11-20");
        mockMvc.perform(post("/api/v1/expenses/{id}/archive", archived).header("Authorization", owner.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.archived").value(true));

        String all = body("/api/v1/expenses");
        assertThat(JsonPath.<List<String>>read(all, "$.content[*].id")).containsExactly(rent, ads, old);
        assertThat(((Number) JsonPath.read(all, "$.totalAmount")).longValue()).isEqualTo(60_000);

        String november = body("/api/v1/expenses?from=2026-11-01&to=2026-11-30");
        assertThat(JsonPath.<List<String>>read(november, "$.content[*].id")).containsExactly(rent, ads);
        assertThat(((Number) JsonPath.read(november, "$.totalAmount")).longValue()).isEqualTo(50_000);

        assertThat(JsonPath.<List<String>>read(body("/api/v1/expenses?category=rent"), "$.content[*].id")).containsExactly(rent);
        assertThat(JsonPath.<List<String>>read(body("/api/v1/expenses?archived=true"), "$.content[*].id")).containsExactly(archived);
        assertThat(JsonPath.<List<String>>read(body("/api/v1/expenses?archived=all"), "$.content[*].id"))
                .containsExactly(rent, archived, ads, old);
        mockMvc.perform(get("/api/v1/expenses?archived=maybe").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/expenses?size=101").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
    }

    private String body(String path) throws Exception {
        return mockMvc.perform(get(path).header("Authorization", owner.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static MockHttpServletRequestBuilder patchRequest(String id, String body) {
        return patch("/api/v1/expenses/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void editWithVersionThenArchiveLocksIt() throws Exception {
        String id = createOk("ADS", 30_000, "2026-11-01");
        mockMvc.perform(patchRequest(id, "{\"amount\":35000,\"note\":\"More boost\",\"version\":0}")
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(35_000))
                .andExpect(jsonPath("$.note").value("More boost"))
                .andExpect(jsonPath("$.expenseDate").value("2026-11-01"))
                .andExpect(jsonPath("$.updatedByName").value("expense Owner"))
                .andExpect(jsonPath("$.version").value(1));
        // The form still had version 0.
        mockMvc.perform(patchRequest(id, "{\"amount\":36000,\"version\":0}").header("Authorization", owner.bearer()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        // OTHER without a note is refused on edit too.
        mockMvc.perform(patchRequest(id, "{\"category\":\"OTHER\",\"note\":\"\",\"version\":1}").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/expenses/{id}/archive", id).header("Authorization", owner.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.archived").value(true));
        mockMvc.perform(post("/api/v1/expenses/{id}/archive", id).header("Authorization", owner.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mockMvc.perform(patchRequest(id, "{\"amount\":1,\"version\":2}").header("Authorization", owner.bearer()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXPENSE_ARCHIVED"));
        assertThat(mongoTemplate.findById(new ObjectId(id), Document.class, "expenses").getLong("amount")).isEqualTo(35_000);
    }

    @Test
    void unknownOrMalformedIdsAre404() throws Exception {
        for (String id : List.of(new ObjectId().toHexString(), "not-an-id")) {
            mockMvc.perform(get("/api/v1/expenses/{id}", id).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            mockMvc.perform(patchRequest(id, "{\"amount\":1,\"version\":0}").header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/v1/expenses/{id}/archive", id).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void permissions() throws Exception {
        String id = createOk("ADS", 30_000, "2026-11-01");
        String accountant = bearerForStaff(owner.shopId(), Role.ACCOUNTANT);
        String onlyView = bearerForStaff(owner.shopId(), Role.ACCOUNTANT, Set.of(Permission.PROFIT_VIEW));
        String onlyManage = bearerForStaff(owner.shopId(), Role.ACCOUNTANT, Set.of(Permission.EXPENSE_MANAGE));

        // Accountant (default) and a user with only EXPENSE_MANAGE can do everything here.
        for (String bearer : List.of(accountant, onlyManage)) {
            mockMvc.perform(get("/api/v1/expenses").header("Authorization", bearer)).andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/expenses/{id}", id).header("Authorization", bearer)).andExpect(status().isOk());
            create(bearer, json(UUID.randomUUID().toString(), "RENT", 100, "2026-11-02", null)).andExpect(status().isCreated());
        }
        // PROFIT_VIEW alone: read, but no writes.
        mockMvc.perform(get("/api/v1/expenses").header("Authorization", onlyView)).andExpect(status().isOk());
        create(onlyView, json(UUID.randomUUID().toString(), "RENT", 100, "2026-11-02", null)).andExpect(status().isForbidden());
        mockMvc.perform(patchRequest(id, "{\"amount\":1,\"version\":0}").header("Authorization", onlyView))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/expenses/{id}/archive", id).header("Authorization", onlyView))
                .andExpect(status().isForbidden());

        // Moderator and packer: nothing. Admin: no shop. No token: 401.
        for (String bearer : List.of(bearerForStaff(owner.shopId(), Role.MODERATOR), bearerForStaff(owner.shopId(), Role.PACKER),
                bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of()))) {
            mockMvc.perform(get("/api/v1/expenses").header("Authorization", bearer)).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/expenses/{id}", id).header("Authorization", bearer)).andExpect(status().isForbidden());
            create(bearer, json(UUID.randomUUID().toString(), "RENT", 100, "2026-11-02", null)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/expenses/{id}/archive", id).header("Authorization", bearer)).andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/expenses")).andExpect(status().isUnauthorized());
        assertThat(mongoTemplate.count(new Query(), "expenses")).isEqualTo(3);
        assertThat(mongoTemplate.findById(new ObjectId(id), Document.class, "expenses").getBoolean("archived")).isFalse();
    }
}
