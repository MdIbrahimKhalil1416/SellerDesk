package com.sellerdesk.cod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.courier.provider.mock.MockCourierProvider;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The HTTP layer of {@code CodController}: COD_VIEW for reads, COD_MANAGE for writes; the
 * accountant can do everything, moderators and packers nothing (docs/modules/COD.md §5).
 */
class CodControllerTest extends MongoIntegrationTestBase {

    @Autowired
    private MockCourierProvider mockCourier;

    private TestOwner owner;
    private CodTestApi.Parcel parcel;
    private String settlementId;

    @BeforeEach
    void setUp() throws Exception {
        mockCourier.reset();
        owner = createVerifiedOwner("cod-http");
        CodTestApi api = new CodTestApi(mockMvc);
        parcel = api.delivered(owner.bearer(), "CH-1");
        settlementId = CodTestApi.id(api.createOk(owner.bearer(), parcel.shipmentId()));
    }

    private List<Supplier<MockHttpServletRequestBuilder>> reads() {
        return List.of(() -> get("/api/v1/cod/shipments/unsettled"), () -> get("/api/v1/cod/shipments/missing-fees"),
                () -> get("/api/v1/cod/settlements"), () -> get("/api/v1/cod/settlements/{id}", settlementId),
                () -> get("/api/v1/cod/summary"));
    }

    private List<Supplier<MockHttpServletRequestBuilder>> writes() {
        return List.of(
                () -> CodTestApi.createRequest(UUID.randomUUID().toString(), List.of(parcel.shipmentId()), ""),
                () -> CodTestApi.paymentRequest(settlementId, UUID.randomUUID().toString(), 100),
                () -> CodTestApi.reasonRequest(settlementId, "dispute", "check"),
                () -> post("/api/v1/cod/settlements/{id}/resolve", settlementId),
                () -> CodTestApi.reasonRequest(settlementId, "void", "mistake"),
                () -> patch("/api/v1/cod/shipments/{id}/fees", parcel.shipmentId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codFee\":1}"));
    }

    @Test
    void moderatorsAndPackersGet403EverywhereAndNothingChanges() throws Exception {
        Document before = settlement();
        for (Role role : List.of(Role.MODERATOR, Role.PACKER)) {
            String bearer = bearerForStaff(owner.shopId(), role);
            for (var request : concat(reads(), writes())) {
                mockMvc.perform(request.get().header("Authorization", bearer))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            }
        }
        assertThat(settlement()).isEqualTo(before);
    }

    @Test
    void viewOnlyCanReadButNotWrite() throws Exception {
        String viewer = bearerForStaff(owner.shopId(), Role.ACCOUNTANT, Set.of(Permission.COD_VIEW));
        for (var request : reads()) {
            mockMvc.perform(request.get().header("Authorization", viewer)).andExpect(status().isOk());
        }
        for (var request : writes()) {
            mockMvc.perform(request.get().header("Authorization", viewer)).andExpect(status().isForbidden());
        }
    }

    @Test
    void theAccountantCanDoEverything() throws Exception {
        String accountant = bearerForStaff(owner.shopId(), Role.ACCOUNTANT);
        for (var request : concat(reads(), writes())) {
            int status = mockMvc.perform(request.get().header("Authorization", accountant)).andReturn().getResponse().getStatus();
            // 200/201, or 409 when the settlement's status does not allow that step: never 403.
            assertThat(status).isIn(200, 201, 409);
        }
        mockMvc.perform(CodTestApi.paymentRequest(settlementId, UUID.randomUUID().toString(), 1).header("Authorization", accountant))
                .andExpect(jsonPath("$.payments[0].recordedBy.name").exists());
    }

    @Test
    void platformAdminAndAnonymousAreRefused() throws Exception {
        String admin = bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of());
        mockMvc.perform(get("/api/v1/cod/summary").header("Authorization", admin)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/cod/summary")).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownOrMalformedIdsAre404() throws Exception {
        for (String id : List.of(new ObjectId().toHexString(), "nope")) {
            mockMvc.perform(get("/api/v1/cod/settlements/{id}", id).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            mockMvc.perform(CodTestApi.paymentRequest(id, UUID.randomUUID().toString(), 1).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(patch("/api/v1/cod/shipments/{id}/fees", id).header("Authorization", owner.bearer())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"codFee\":1}")).andExpect(status().isNotFound());
        }
        mockMvc.perform(CodTestApi.createRequest(UUID.randomUUID().toString(), List.of(new ObjectId().toHexString()), "")
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("shipmentIds[0]"));
    }

    @Test
    void validation() throws Exception {
        String rid = UUID.randomUUID().toString();
        for (String bad : List.of(
                "{\"requestId\":\"%s\",\"provider\":\"MOCK\",\"shipmentIds\":[]}".formatted(rid),
                "{\"requestId\":\"nope\",\"provider\":\"MOCK\",\"shipmentIds\":[\"%s\"]}".formatted(parcel.shipmentId()),
                "{\"requestId\":\"%s\",\"shipmentIds\":[\"%s\"]}".formatted(rid, parcel.shipmentId()))) {
            mockMvc.perform(post("/api/v1/cod/settlements").header("Authorization", owner.bearer())
                            .contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mockMvc.perform(CodTestApi.paymentRequest(settlementId, rid, 0).header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(CodTestApi.reasonRequest(settlementId, "dispute", " ").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/cod/settlements?status=LOST").header("Authorization", owner.bearer()))
                .andExpect(status().isBadRequest());
        assertThat(mongoTemplate.count(new Query(), "cod_settlements")).isOne();
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }

    private Document settlement() {
        return mongoTemplate.findById(new ObjectId(settlementId), Document.class, "cod_settlements");
    }
}
