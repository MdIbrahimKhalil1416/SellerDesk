package com.sellerdesk.realtime.service;

import com.sellerdesk.order.service.OrderStatusChangedEvent;
import com.sellerdesk.realtime.model.RealtimeEvent;
import com.sellerdesk.realtime.model.RealtimeEventType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends {@link RealtimeEvent}s to the sockets, <b>after the commit only</b> (docs/modules/REALTIME.md §4).
 *
 * <ul>
 *   <li>{@code AFTER_COMMIT}: a rolled-back write never sends an event.</li>
 *   <li>{@code fallbackExecution = true}: services that write outside a Spring transaction
 *       (single-document updates) still send, at once.</li>
 *   <li>The push runs on {@code realtimeExecutor}, submitted by hand (not {@code @Async}) so a full
 *       queue is caught here: the event is dropped and {@code realtime.dropped} counts it. A
 *       realtime failure never breaks the write that caused it (§8 rule 6).</li>
 * </ul>
 */
@Slf4j
@Component
public class RealtimeEventListener {

    private final ShopSessionRegistry registry;
    private final Executor executor;
    private final Counter dropped;

    public RealtimeEventListener(ShopSessionRegistry registry, @Qualifier("realtimeExecutor") Executor executor,
                                 ObjectProvider<MeterRegistry> meters) {
        this.registry = registry;
        this.executor = executor;
        MeterRegistry meterRegistry = meters.getIfAvailable();
        this.dropped = meterRegistry == null ? null : meterRegistry.counter("realtime.dropped");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(RealtimeEvent event) {
        dispatch(event);
    }

    /** Order created or status changed (incl. courier events): one bridge instead of a publish per call site. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderStatusChanged(OrderStatusChangedEvent event) {
        dispatch(new RealtimeEvent(event.shopId(), RealtimeEventType.ORDER_CHANGED, event.orderId()));
    }

    void dispatch(RealtimeEvent event) {
        try {
            executor.execute(() -> {
                try {
                    registry.send(event);
                } catch (RuntimeException e) {
                    log.warn("Realtime push of {} failed: {}", event.type(), e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            if (dropped != null) {
                dropped.increment();
            }
            log.debug("Realtime queue full, dropped {}", event.type());
        } catch (RuntimeException e) {
            log.warn("Realtime dispatch of {} failed: {}", event.type(), e.getMessage());
        }
    }
}
