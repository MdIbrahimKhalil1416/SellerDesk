package com.sellerdesk.returns.service;

import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.courier.service.ShipmentReturnedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Creates the return when the courier reports a shipment {@code RETURNED} (docs/modules/RETURNS.md §4a).
 *
 * <p><b>After the commit</b>: the shipment update is the courier's fact and must never fail or roll
 * back because of a returns problem. So this runs only once that transaction has committed, and
 * in its own new transaction ({@link ReturnService#createFromShipment}).
 *
 * <p>The cost: if the server stops between the commit and this listener, the event is lost. The
 * hourly {@link ReturnJobs#sweepReturnedShipments sweep} creates those returns; the unique index on
 * {@code shipmentId} makes a repeat harmless. That is also why every error here is only logged.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReturnCreationListener {

    private final ReturnService returnService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onShipmentReturned(ShipmentReturnedEvent event) {
        try {
            // The shop comes from the event, which comes from our own shipment record. Set here on
            // purpose, not taken from whatever context the calling thread still has.
            SystemActorScope.runAs(event.shopId(), SystemActor.courier(event.providerName()),
                    () -> returnService.createFromShipment(event.shipmentId()));
        } catch (RuntimeException e) {
            log.warn("Could not create the return for returned shipment {} (the sweep will retry): {}",
                    event.shipmentId(), e.toString());
        }
    }
}
