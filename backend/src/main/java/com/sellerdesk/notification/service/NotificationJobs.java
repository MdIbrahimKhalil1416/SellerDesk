package com.sellerdesk.notification.service;

import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.cod.service.SettlementService;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.inventory.dto.StockRow;
import com.sellerdesk.inventory.service.InventoryService;
import com.sellerdesk.inventory.service.StockStatus;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.order.service.OrderService;
import com.sellerdesk.shop.repository.ShopRoutingRepository;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The scheduled notification jobs (docs/modules/NOTIFICATIONS.md §3–4).
 *
 * <p><b>No request, no JWT</b>: {@code TenantContext} is empty when a job starts. Each job asks
 * {@link ShopRoutingRepository} for the active shop ids (the only cross-shop read, ids only) and
 * then works on <b>one shop at a time</b> inside {@link SystemActorScope#runAs}, which sets the
 * shop and a system actor and <b>restores both in {@code finally}</b>, also when the work throws. So
 * a pooled scheduler thread never carries one shop's id into the next shop or the next job.
 *
 * <p><b>One shop failing never stops the others</b>: each shop is wrapped in its own try/catch;
 * the failure is counted and logged, and the loop continues. Each shop's work is capped.
 *
 * <p><b>Safe to run twice</b> (a retry, or two instances one day): every notification has a dedupe
 * key, so a second run creates nothing and sends no mail.
 *
 * <p>Schedules come from {@code sellerdesk.notifications.*}; {@code jobs-enabled=false} (tests,
 * or an instance that should not run them) turns the scheduled runs off. Tests call the public
 * methods directly.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationJobs {

    public static final ZoneId ZONE = ZoneId.of("Asia/Dhaka");
    static final int SHOP_PAGE = 100;
    static final int LOW_STOCK_PER_SHOP = 200;
    static final int STALE_PER_SHOP = 100;
    /** Older PENDING orders are forgotten, not reminded about forever. */
    static final Duration STALE_MAX_AGE = Duration.ofDays(7);

    private final ShopRoutingRepository shopRouting;
    private final NotificationService notificationService;
    private final NotificationMailer mailer;
    private final InventoryService inventoryService;
    private final OrderService orderService;
    private final SettlementService settlementService;
    private final ShopService shopService;
    private final Clock clock;

    @Value("${sellerdesk.notifications.jobs-enabled:true}")
    private boolean jobsEnabled;

    /** What one run did. */
    public record RunResult(int shops, int failedShops, int created) {
    }

    // ==== Schedules ======================================================================

    @Scheduled(fixedDelayString = "${sellerdesk.notifications.low-stock-interval:PT30M}",
            initialDelayString = "${sellerdesk.notifications.low-stock-interval:PT30M}")
    void scheduledLowStock() {
        if (jobsEnabled) {
            lowStockSweep();
        }
    }

    @Scheduled(fixedDelayString = "${sellerdesk.notifications.stale-pending-interval:PT1H}",
            initialDelayString = "${sellerdesk.notifications.stale-pending-interval:PT1H}")
    void scheduledStalePending() {
        if (jobsEnabled) {
            stalePendingSweep();
        }
    }

    @Scheduled(cron = "${sellerdesk.notifications.daily-summary-cron:0 0 8 * * *}", zone = "Asia/Dhaka")
    void scheduledDailySummary() {
        if (jobsEnabled) {
            dailySummary(LocalDate.now(clock.withZone(ZONE)).minusDays(1));
        }
    }

    // ==== Jobs ===========================================================================

    /**
     * Low and sold-out variants of active products. One alert per variant per "episode": the key
     * holds the variant's newest stock-in, so a restock starts a new episode. Owners who opted in
     * get one digest email per run with the new alerts.
     */
    public RunResult lowStockSweep() {
        return forEachShop("lowStockSweep", shopId -> {
            List<StockRow> rows = inventoryService.lowStock(0, LOW_STOCK_PER_SHOP).content();
            if (rows.isEmpty()) {
                return 0;
            }
            Map<String, String> lastStockIn = inventoryService.lastStockInMovementIds(rows.stream().map(StockRow::variantId).toList());
            List<Notification> created = new ArrayList<>();
            for (StockRow r : rows) {
                String episode = lastStockIn.getOrDefault(r.variantId(), "none");
                boolean out = r.stockStatus() == StockStatus.OUT;
                String title = (out ? "Out of stock: " : "Low stock: ") + r.sku();
                String message = (out ? "Nothing left to sell" : "Only " + r.available() + " left to sell")
                        + " (threshold " + r.lowStockThreshold() + ")."
                        + (r.reserved() > 0 ? " " + r.reserved() + " more reserved for confirmed orders." : "");
                notificationService.create(new NewNotification(NotificationType.LOW_STOCK, title,
                                r.productName() + " " + r.variantName() + ": " + message,
                                new NotificationLink(NotificationLink.Kind.VARIANT, r.variantId()),
                                "LOW_STOCK:" + r.variantId() + ":" + episode))
                        .ifPresent(created::add);
            }
            if (!created.isEmpty()) {
                StringBuilder text = new StringBuilder("These products are running low:\n");
                created.forEach(n -> text.append("- ").append(n.getTitle()).append(": ").append(n.getMessage()).append('\n'));
                mailer.maybeEmail(NotificationMailer.Kind.LOW_STOCK_DIGEST, created,
                        NotificationTexts.count(created.size(), "product") + " low on stock", text.toString());
            }
            return created.size();
        });
    }

    /** PENDING orders older than the shop's {@code stalePendingHours} (and younger than 7 days). Once per order. */
    public RunResult stalePendingSweep() {
        return forEachShop("stalePendingSweep", shopId -> {
            int hours = shopService.notificationProfile().settings().stalePendingHours();
            Instant now = Instant.now(clock);
            int created = 0;
            for (OrderService.PendingOrder o : orderService.pendingCreatedBetween(now.minus(STALE_MAX_AGE),
                    now.minus(Duration.ofHours(hours)), STALE_PER_SHOP)) {
                long waited = Duration.between(o.createdAt(), now).toHours();
                String customer = o.customerName() == null ? "The" : o.customerName() + "'s";
                if (notificationService.create(new NewNotification(NotificationType.STALE_PENDING_ORDER,
                        o.orderNumber() + " waiting " + waited + " h",
                        customer + " order is still PENDING. Confirm or cancel it.",
                        new NotificationLink(NotificationLink.Kind.ORDER, o.orderId()), "STALE_PENDING:" + o.orderId())).isPresent()) {
                    created++;
                }
            }
            return created;
        });
    }

    /**
     * Yesterday in one notification (for REPORT_VIEW: it contains money), and in one email if the
     * shop opted in. {@code day} is a Dhaka day.
     */
    public RunResult dailySummary(LocalDate day) {
        return forEachShop("dailySummary", shopId -> {
            Instant from = day.atStartOfDay(ZONE).toInstant();
            Instant to = day.plusDays(1).atStartOfDay(ZONE).toInstant();
            OrderService.DayCounts c = orderService.dayCounts(from, to);
            long outstanding = settlementService.summary().stream().mapToLong(CodResponses.Outstanding::outstanding).sum();
            long lowStock = inventoryService.lowStock(0, 1).totalElements();
            String title = "Daily summary for " + NotificationTexts.day(day);
            String message = NotificationTexts.count(c.created(), "new order") + ", " + c.delivered() + " delivered, "
                    + c.returned() + " returned, " + c.cancelled() + " cancelled. COD outstanding "
                    + NotificationTexts.taka(outstanding) + ". " + NotificationTexts.count(lowStock, "variant") + " low on stock.";
            return notificationService.create(new NewNotification(NotificationType.DAILY_SUMMARY, title, message,
                            new NotificationLink(NotificationLink.Kind.DASHBOARD, null), "DAILY:" + day))
                    .map(n -> {
                        mailer.maybeEmail(NotificationMailer.Kind.DAILY_SUMMARY, List.of(n), title, message);
                        return 1;
                    })
                    .orElse(0);
        });
    }

    // ==== Per-shop loop ==================================================================

    /**
     * Runs {@code work} once per active shop, each inside its own {@link SystemActorScope} and its
     * own try/catch. Package-private for tests.
     *
     * @param work returns how many notifications it created
     */
    RunResult forEachShop(String job, Function<String, Integer> work) {
        int shops = 0;
        int failed = 0;
        int created = 0;
        String after = null;
        while (true) {
            List<String> page;
            try {
                page = shopRouting.activeShopIds(after, SHOP_PAGE);
            } catch (RuntimeException e) {
                log.warn("{}: could not list shops: {}", job, e.toString());
                break;
            }
            for (String shopId : page) {
                shops++;
                try {
                    created += SystemActorScope.runAs(shopId, SystemActor.system(), () -> work.apply(shopId));
                } catch (RuntimeException e) {
                    failed++;
                    // The shop and what failed, never the data.
                    log.warn("{} failed for shop {}: {}", job, shopId, e.toString());
                }
            }
            if (page.size() < SHOP_PAGE) {
                break;
            }
            after = page.get(page.size() - 1);
        }
        log.info("{}: {} shops, {} failed, {} notifications", job, shops, failed, created);
        return new RunResult(shops, failed, created);
    }
}
