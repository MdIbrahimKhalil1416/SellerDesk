package com.sellerdesk.realtime.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.order.model.OrderStatus;
import com.sellerdesk.order.service.OrderStatusChangedEvent;
import com.sellerdesk.realtime.model.RealtimeEvent;
import com.sellerdesk.realtime.model.RealtimeEventType;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.event.TransactionalEventListenerFactory;

class RealtimeEventListenerTest {

    private final ShopSessionRegistry registry = mock(ShopSessionRegistry.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @SuppressWarnings("unchecked")
    private ObjectProvider<MeterRegistry> meterProvider() {
        ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(meters);
        return provider;
    }

    @AfterEach
    void clearSync() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void sendsOnTheExecutor() {
        RealtimeEventListener listener = new RealtimeEventListener(registry, Runnable::run, meterProvider());
        RealtimeEvent e = new RealtimeEvent("shopA", RealtimeEventType.STOCK_CHANGED, "v1");
        listener.on(e);
        verify(registry).send(e);
    }

    @Test
    void orderStatusChangeBecomesOrderChanged() {
        RealtimeEventListener listener = new RealtimeEventListener(registry, Runnable::run, meterProvider());
        listener.onOrderStatusChanged(new OrderStatusChangedEvent("shopA", "o1", null, OrderStatus.PENDING));
        verify(registry).send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
    }

    @Test
    void fullQueueDropsTheEventAndCountsIt() {
        Executor full = r -> {
            throw new RejectedExecutionException("full");
        };
        RealtimeEventListener listener = new RealtimeEventListener(registry, full, meterProvider());
        assertThatCode(() -> listener.on(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1")))
                .doesNotThrowAnyException();
        assertThat(meters.counter("realtime.dropped").count()).isEqualTo(1.0);
    }

    @Test
    void pushFailureNeverReachesTheCaller() {
        org.mockito.Mockito.doThrow(new IllegalStateException("boom")).when(registry).send(org.mockito.ArgumentMatchers.any());
        RealtimeEventListener listener = new RealtimeEventListener(registry, Runnable::run, meterProvider());
        assertThatCode(() -> listener.on(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1")))
                .doesNotThrowAnyException();
    }

    // ---- after-commit semantics, with the real Spring event infrastructure -------------

    private ApplicationEventPublisher contextWithListener() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        ctx.registerBean(TransactionalEventListenerFactory.class);
        ctx.registerBean(org.springframework.context.event.EventListenerMethodProcessor.class);
        ctx.registerBean(RealtimeEventListener.class, () -> new RealtimeEventListener(registry, Runnable::run, meterProvider()));
        ctx.refresh();
        return ctx;
    }

    @Test
    void rolledBackTransactionSendsNothing() {
        ApplicationEventPublisher publisher = contextWithListener();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        publisher.publishEvent(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
        for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
            s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
        verify(registry, never()).send(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void committedTransactionSendsOnce() {
        ApplicationEventPublisher publisher = contextWithListener();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        RealtimeEvent e = new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1");
        publisher.publishEvent(e);
        verify(registry, never()).send(e); // not before the commit
        for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
            s.afterCommit();
            s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
        verify(registry).send(e);
    }
}
