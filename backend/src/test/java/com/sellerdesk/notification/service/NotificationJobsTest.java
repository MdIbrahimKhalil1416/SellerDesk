package com.sellerdesk.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.cod.service.SettlementService;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.inventory.dto.StockRow;
import com.sellerdesk.inventory.service.InventoryService;
import com.sellerdesk.inventory.service.StockStatus;
import com.sellerdesk.inventory.service.ThresholdSource;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.order.service.OrderService;
import com.sellerdesk.product.model.ProductStatus;
import com.sellerdesk.shop.model.ShopSettings;
import com.sellerdesk.shop.repository.ShopRoutingRepository;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContextHolder;

/** The per-shop loop and the job rules, with every collaborator mocked (docs/modules/NOTIFICATIONS.md §4, §9). */
class NotificationJobsTest {

    private static final Instant NOW = Instant.parse("2026-11-29T04:00:00Z"); // 10:00 Dhaka

    private final ShopRoutingRepository shopRouting = mock(ShopRoutingRepository.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final NotificationMailer mailer = mock(NotificationMailer.class);
    private final InventoryService inventoryService = mock(InventoryService.class);
    private final OrderService orderService = mock(OrderService.class);
    private final SettlementService settlementService = mock(SettlementService.class);
    private final ShopService shopService = mock(ShopService.class);
    private final NotificationJobs jobs = new NotificationJobs(shopRouting, notificationService, mailer, inventoryService,
            orderService, settlementService, shopService, Clock.fixed(NOW, ZoneOffset.UTC));

    private static String id() {
        return new ObjectId().toHexString();
    }

    @Test
    void oneShopFailingNeverStopsTheOthersAndTheTenantIsAlwaysCleared() {
        String a = id();
        String b = id();
        String c = id();
        when(shopRouting.activeShopIds(isNull(), anyInt())).thenReturn(List.of(a, b, c));
        List<String> seen = new ArrayList<>();

        NotificationJobs.RunResult result = jobs.forEachShop("test", shopId -> {
            // Inside the scope: exactly this shop, and the system actor.
            assertThat(TenantContext.getShopId()).isEqualTo(shopId);
            assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isInstanceOf(SystemActor.class);
            seen.add(shopId);
            if (shopId.equals(b)) {
                throw new IllegalStateException("broken data in shop b");
            }
            return 2;
        });

        assertThat(seen).containsExactly(a, b, c);
        assertThat(result).isEqualTo(new NotificationJobs.RunResult(3, 1, 4));
        assertThat(TenantContext.getShopId()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void shopsArePagedById() {
        List<String> first = IntStream.range(0, NotificationJobs.SHOP_PAGE).mapToObj(i -> id()).toList();
        String last = id();
        when(shopRouting.activeShopIds(isNull(), anyInt())).thenReturn(first);
        when(shopRouting.activeShopIds(eq(first.get(first.size() - 1)), anyInt())).thenReturn(List.of(last));

        assertThat(jobs.forEachShop("test", shopId -> 0).shops()).isEqualTo(NotificationJobs.SHOP_PAGE + 1);
    }

    @Test
    void aBrokenShopListIsLoggedNotThrown() {
        when(shopRouting.activeShopIds(any(), anyInt())).thenThrow(new IllegalStateException("db down"));
        assertThat(jobs.forEachShop("test", shopId -> 1)).isEqualTo(new NotificationJobs.RunResult(0, 0, 0));
    }

    @Test
    void lowStockKeysHoldTheEpisodeAndOnlyNewAlertsAreMailed() {
        String shop = id();
        String v1 = id();
        String v2 = id();
        when(shopRouting.activeShopIds(isNull(), anyInt())).thenReturn(List.of(shop));
        when(inventoryService.lowStock(0, NotificationJobs.LOW_STOCK_PER_SHOP)).thenReturn(PageResponse.of(List.of(
                row(v1, "TEE-M", 2, StockStatus.LOW), row(v2, "CAP-1", 0, StockStatus.OUT)), 0, 200, 2));
        when(inventoryService.lastStockInMovementIds(anyCollection())).thenReturn(Map.of(v1, "m-7"));
        Notification created = new Notification();
        created.setId(id());
        created.setTitle("Low stock: TEE-M");
        created.setMessage("…");
        when(notificationService.create(any())).thenReturn(Optional.of(created), Optional.empty()); // CAP-1 already told

        assertThat(jobs.lowStockSweep().created()).isOne();

        ArgumentCaptor<NewNotification> specs = ArgumentCaptor.forClass(NewNotification.class);
        verify(notificationService, times(2)).create(specs.capture());
        assertThat(specs.getAllValues()).extracting(NewNotification::dedupeKey)
                .containsExactly("LOW_STOCK:" + v1 + ":m-7", "LOW_STOCK:" + v2 + ":none");
        assertThat(specs.getAllValues().get(1).title()).isEqualTo("Out of stock: CAP-1");
        assertThat(specs.getAllValues()).allMatch(s -> s.type() == NotificationType.LOW_STOCK);
        verify(mailer).maybeEmail(eq(NotificationMailer.Kind.LOW_STOCK_DIGEST), eq(List.of(created)), any(), any());
    }

    @Test
    void stalePendingUsesTheShopsHoursAndAKeyPerOrder() {
        String shop = id();
        String order = id();
        when(shopRouting.activeShopIds(isNull(), anyInt())).thenReturn(List.of(shop));
        when(shopService.notificationProfile()).thenReturn(new ShopService.NotificationProfile("Rahim Fashion", id(),
                new ShopSettings(6_000, 12_000, 5, "SD", 6, null)));
        when(orderService.pendingCreatedBetween(any(), any(), anyInt())).thenReturn(List.of(
                new OrderService.PendingOrder(order, "SD-7", "Rahim", NOW.minusSeconds(26 * 3600))));
        when(notificationService.create(any())).thenReturn(Optional.of(new Notification()));

        assertThat(jobs.stalePendingSweep().created()).isOne();

        verify(orderService).pendingCreatedBetween(NOW.minusSeconds(7 * 24 * 3600), NOW.minusSeconds(6 * 3600),
                NotificationJobs.STALE_PER_SHOP);
        ArgumentCaptor<NewNotification> spec = ArgumentCaptor.forClass(NewNotification.class);
        verify(notificationService).create(spec.capture());
        assertThat(spec.getValue().dedupeKey()).isEqualTo("STALE_PENDING:" + order);
        assertThat(spec.getValue().title()).isEqualTo("SD-7 waiting 26 h");
        verify(mailer, never()).maybeEmail(any(), any(), any(), any());
    }

    @Test
    void dailySummaryUsesTheDhakaDayAndMailsOnlyWhenCreated() {
        String shop = id();
        when(shopRouting.activeShopIds(isNull(), anyInt())).thenReturn(List.of(shop));
        when(orderService.dayCounts(any(), any())).thenReturn(new OrderService.DayCounts(18, 12, 2, 1));
        when(settlementService.summary()).thenReturn(List.of());
        when(inventoryService.lowStock(0, 1)).thenReturn(PageResponse.of(List.of(), 0, 1, 3));
        when(notificationService.create(any())).thenReturn(Optional.empty()); // already made today

        jobs.dailySummary(LocalDate.of(2026, 11, 28));

        // 28 Nov in Dhaka = 27 Nov 18:00 UTC .. 28 Nov 18:00 UTC.
        verify(orderService).dayCounts(Instant.parse("2026-11-27T18:00:00Z"), Instant.parse("2026-11-28T18:00:00Z"));
        ArgumentCaptor<NewNotification> spec = ArgumentCaptor.forClass(NewNotification.class);
        verify(notificationService).create(spec.capture());
        assertThat(spec.getValue().dedupeKey()).isEqualTo("DAILY:2026-11-28");
        assertThat(spec.getValue().message()).isEqualTo(
                "18 new orders, 12 delivered, 2 returned, 1 cancelled. COD outstanding ৳0. 3 variants low on stock.");
        verify(mailer, never()).maybeEmail(any(), any(), any(), any());
    }

    private static StockRow row(String variantId, String sku, int available, StockStatus status) {
        return new StockRow(id(), "Tee", null, ProductStatus.ACTIVE, variantId, sku, "M", true, available + 1, 1, available, 5,
                ThresholdSource.SHOP, status);
    }
}
