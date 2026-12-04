package com.sellerdesk.realtime.dto;

/**
 * Response of {@code POST /api/v1/realtime/ticket}. Never logged.
 */
public record TicketResponse(
        String ticket,
        long expiresInSeconds) {
}
