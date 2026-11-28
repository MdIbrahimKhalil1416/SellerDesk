package com.sellerdesk.returns.service;

import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.courier.repository.ShipmentRoutingRepository.ShipmentRoute;
import com.sellerdesk.courier.service.ShipmentReads;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The returns sweep (docs/modules/RETURNS.md §4a): creates the returns that the after-commit
 * listener missed (server stopped right after the courier event, or the listener failed).
 *
 * <p>No logged-in user and no {@code TenantContext}: shipments are found across all shops (ids
 * only) and each one is handled inside its own shop with {@link SystemActorScope}. Shipments that
 * already have a return cost one cheap lookup each. One failure never stops the others.
 *
 * <p>Off when {@code sellerdesk.returns.jobs-enabled=false} (tests call
 * {@link #sweepReturnedShipments} directly).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReturnJobs {

    /** How far back the sweep looks; long enough to cover an outage over a weekend. */
    static final Duration LOOK_BACK = Duration.ofDays(7);
    static final int PAGE = 200;

    private final ShipmentReads shipmentReads;
    private final ReturnService returnService;
    private final Clock clock;

    @Value("${sellerdesk.returns.jobs-enabled:true}")
    private boolean jobsEnabled;

    @Scheduled(fixedDelayString = "${sellerdesk.returns.sweep-interval:PT1H}",
            initialDelayString = "${sellerdesk.returns.sweep-interval:PT1H}")
    void scheduledSweep() {
        if (jobsEnabled) {
            sweepReturnedShipments();
        }
    }

    /** @return returns created */
    public int sweepReturnedShipments() {
        Instant since = Instant.now(clock).minus(LOOK_BACK);
        int created = 0;
        for (int skip = 0; ; skip += PAGE) {
            List<ShipmentRoute> page = shipmentReads.returnedSince(since, skip, PAGE);
            for (ShipmentRoute route : page) {
                try {
                    Optional<String> id = SystemActorScope.runAs(route.shopId(), SystemActor.system(),
                            () -> returnService.createFromShipment(route.shipmentId()));
                    if (id.isPresent()) {
                        created++;
                        log.info("Returns sweep: created return {} for shipment {}", id.get(), route.shipmentId());
                    }
                } catch (RuntimeException e) {
                    log.warn("Returns sweep failed for shipment {}: {}", route.shipmentId(), e.toString());
                }
            }
            if (page.size() < PAGE) {
                return created;
            }
        }
    }
}
