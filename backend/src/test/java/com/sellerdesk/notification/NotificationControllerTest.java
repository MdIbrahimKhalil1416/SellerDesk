package com.sellerdesk.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.notification.service.NewNotification;
import com.sellerdesk.notification.service.NotificationService;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.List;
import java.util.Set;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The notification endpoints: per-permission visibility, per-user read state (docs/modules/NOTIFICATIONS.md §7). */
class NotificationControllerTest extends MongoIntegrationTestBase {

    @Autowired
    private NotificationService notificationService;

    private TestOwner owner;
    private String lowStock;
    private String settlementDiff;

    @BeforeEach
    void setUp() throws Exception {
        owner = createVerifiedOwner("notify-http");
        lowStock = create(owner.shopId(), NotificationType.LOW_STOCK, "LOW_STOCK:a:none");
        Thread.sleep(5); // distinct createdAt
        settlementDiff = create(owner.shopId(), NotificationType.SETTLEMENT_DIFFERENCE, "SETTLEMENT_DIFF:s:1");
    }

    private String create(String shopId, NotificationType type, String key) {
        Notification n = SystemActorScope.runAs(shopId, SystemActor.system(), () -> notificationService.create(new NewNotification(
                type, type + " title", "message", new NotificationLink(NotificationLink.Kind.DASHBOARD, null), key))).orElseThrow();
        return n.getId();
    }

    @Test
    void listIsNewestFirstWithUnreadFilterAndPaging() throws Exception {
        mockMvc.perform(get("/api/v1/notifications").header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(settlementDiff))
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.content[0].dedupeKey").doesNotExist());
        mockMvc.perform(get("/api/v1/notifications?size=1&page=1").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.content[0].id").value(lowStock));

        mockMvc.perform(post("/api/v1/notifications/{id}/read", lowStock).header("Authorization", owner.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));
        mockMvc.perform(get("/api/v1/notifications?unread=true").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(settlementDiff));
        mockMvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void readStateIsPerUserAndTypesFollowPermissions() throws Exception {
        String packer = bearerForStaff(owner.shopId(), Role.PACKER); // STOCK_VIEW, no COD_VIEW

        mockMvc.perform(get("/api/v1/notifications").header("Authorization", packer))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("LOW_STOCK"));
        mockMvc.perform(post("/api/v1/notifications/{id}/read", settlementDiff).header("Authorization", packer))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // The packer reads it; the owner still has it unread.
        mockMvc.perform(post("/api/v1/notifications/{id}/read", lowStock).header("Authorization", packer)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/notifications/{id}/read", lowStock).header("Authorization", packer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", packer)).andExpect(jsonPath("$.count").value(0));
        mockMvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", owner.bearer())).andExpect(jsonPath("$.count").value(2));
    }

    @Test
    void readAllMarksOnlyWhatTheUserCanSee() throws Exception {
        String packer = bearerForStaff(owner.shopId(), Role.PACKER);
        mockMvc.perform(post("/api/v1/notifications/read-all").header("Authorization", packer))
                .andExpect(jsonPath("$.updated").value(1));
        mockMvc.perform(post("/api/v1/notifications/read-all").header("Authorization", packer))
                .andExpect(jsonPath("$.updated").value(0));
        String body = mockMvc.perform(get("/api/v1/notifications?unread=true").header("Authorization", owner.bearer()))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.content[*].id")).containsExactly(settlementDiff, lowStock);
    }

    @Test
    void unknownIdsAdminAndAnonymous() throws Exception {
        for (String id : List.of(new ObjectId().toHexString(), "nope")) {
            mockMvc.perform(post("/api/v1/notifications/{id}/read", id).header("Authorization", owner.bearer()))
                    .andExpect(status().isNotFound());
        }
        String admin = bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of());
        mockMvc.perform(get("/api/v1/notifications").header("Authorization", admin)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/notifications?size=500").header("Authorization", owner.bearer())).andExpect(status().isBadRequest());
    }
}
