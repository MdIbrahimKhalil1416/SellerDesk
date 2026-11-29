package com.sellerdesk.notification.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.notification.dto.NotificationResponse;
import com.sellerdesk.notification.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * In-app notifications (docs/API.md §9a, docs/modules/NOTIFICATIONS.md §7). Any logged-in shop
 * user; the list contains only the types their permissions allow. A platform admin has no shop
 * and gets 403 from the service.
 */
@Tag(name = "Notifications", description = "In-app alerts: low stock, waiting orders, returns, courier payouts, daily summary")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService service;

    @Operation(summary = "List notifications", description = "Newest first; `unread=true` for the unread ones only.")
    @ApiResponse(responseCode = "200", description = "A page of notifications")
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public PageResponse<NotificationResponse> list(@RequestParam(defaultValue = "false") boolean unread,
                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return service.list(unread, page, size);
    }

    @Operation(summary = "Unread count", description = "For the bell badge; capped at 99.")
    @GetMapping("/unread-count")
    @PreAuthorize("isAuthenticated()")
    public NotificationResponse.UnreadCount unreadCount() {
        return new NotificationResponse.UnreadCount(service.unreadCount());
    }

    @Operation(summary = "Mark read", description = "For the current user only. Idempotent.")
    @ApiResponse(responseCode = "200", description = "The notification")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND (unknown, of another shop, or not visible to this user)",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    public NotificationResponse markRead(@PathVariable String id) {
        return service.markRead(id);
    }

    @Operation(summary = "Mark all read", description = "Every notification the current user can see.")
    @PostMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    public NotificationResponse.ReadAll markAllRead() {
        return new NotificationResponse.ReadAll(service.markAllRead());
    }
}
