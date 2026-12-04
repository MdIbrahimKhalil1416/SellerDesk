package com.sellerdesk.realtime.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.realtime.dto.TicketResponse;
import com.sellerdesk.realtime.service.RealtimeTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * One-time ticket for opening {@code /ws/events} (docs/modules/REALTIME.md §3). Any logged-in shop
 * user may ask; {@code PLATFORM_ADMIN} gets 403. With {@code REALTIME_ENABLED=false} this
 * controller does not exist, so the endpoint answers 404.
 */
@Tag(name = "Realtime", description = "WebSocket live-update tickets")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/realtime")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "sellerdesk.realtime.enabled", havingValue = "true", matchIfMissing = true)
public class RealtimeTicketController {

    private final RealtimeTicketService ticketService;

    @Operation(summary = "Get a single-use 30-second ticket for the live-updates WebSocket")
    @PostMapping("/ticket")
    public ResponseEntity<TicketResponse> ticket() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ticketService.issueTicket());
    }
}
