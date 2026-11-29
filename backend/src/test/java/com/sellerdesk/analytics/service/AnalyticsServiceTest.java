package com.sellerdesk.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.analytics.dto.AnalyticsResponses;
import com.sellerdesk.analytics.repository.AnalyticsQueryRepository;
import com.sellerdesk.cod.service.SettlementService;
import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.inventory.service.InventoryService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.http.HttpStatus;

/** Empty data, caching per shop, and errors (docs/modules/ANALYTICS.md §4, §8). Repository mocked. */
class AnalyticsServiceTest {

    private static final String SHOP_A = new ObjectId().toHexString();
    private static final String SHOP_B = new ObjectId().toHexString();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T06:00:00Z"), ZoneOffset.UTC);

    private final AnalyticsQueryRepository repository = mock(AnalyticsQueryRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final AnalyticsService service = new AnalyticsService(repository, mock(SettlementService.class),
            mock(InventoryService.class), currentUser, new ConcurrentMapCacheManager(CacheConfig.ANALYTICS), CLOCK);

    @BeforeEach
    void setUp() {
        when(currentUser.shopId()).thenReturn(SHOP_A);
        when(repository.run(anyString(), any())).thenReturn(List.of());
    }

    @Test
    void noDataGivesZerosForEveryBucketAndNullRates() {
        AnalyticsResponses.Sales sales = service.sales("2026-10-01", "2026-10-31", "day");

        assertThat(sales.buckets()).hasSize(31).allSatisfy(b -> {
            assertThat(b.orders()).isZero();
            assertThat(b.sales()).isZero();
            assertThat(b.partial()).isFalse();
        });
        assertThat(sales.totals().averageOrderValue()).isZero();
        assertThat(sales.totals().deliveryRate()).isNull();

        AnalyticsResponses.Funnel funnel = service.funnel("2026-10-01", "2026-10-31");
        assertThat(funnel.created()).isZero();
        assertThat(funnel.steps()).allSatisfy(s -> assertThat(s.rate()).isNull());
        assertThat(service.sources("2026-10-01", "2026-10-31").rows()).hasSize(5).allSatisfy(r -> assertThat(r.orders()).isZero());
        AnalyticsResponses.Returns returns = service.returns("2026-10-01", "2026-10-31");
        assertThat(returns.rto().rate()).isNull();
        assertThat(returns.byReason()).isEmpty();
        assertThat(service.couriers("2026-10-01", "2026-10-31").rows()).isEmpty();
        assertThat(service.topProducts("2026-10-01", "2026-10-31", null, null, null).rows()).isEmpty();
    }

    @Test
    void theLastBucketOfARangeEndingTodayIsPartial() {
        AnalyticsResponses.Sales sales = service.sales("2026-11-23", "2026-11-29", "day");
        assertThat(sales.buckets()).last().satisfies(b -> assertThat(b.partial()).isTrue());
        assertThat(sales.buckets().get(0).partial()).isFalse();
    }

    @Test
    void sameShopAndRangeIsServedFromTheCacheButAnotherShopOrRangeIsNot() {
        service.funnel("2026-10-01", "2026-10-31");
        service.funnel("2026-10-01", "2026-10-31");
        verify(repository, times(1)).run(eq("orders"), any());

        when(currentUser.shopId()).thenReturn(SHOP_B);
        service.funnel("2026-10-01", "2026-10-31");
        verify(repository, times(2)).run(eq("orders"), any());

        service.funnel("2026-10-02", "2026-10-31");
        verify(repository, times(3)).run(eq("orders"), any());
    }

    @Test
    void optionsAreValidatedAndATimeoutPassesThrough() {
        assertThatThrownBy(() -> service.sales("2026-10-01", "2026-10-31", "hour")).isInstanceOf(
                com.sellerdesk.common.error.FieldValidationException.class);
        assertThatThrownBy(() -> service.topProducts("2026-10-01", "2026-10-31", "shop", null, null))
                .isInstanceOf(com.sellerdesk.common.error.FieldValidationException.class);
        assertThatThrownBy(() -> service.topProducts("2026-10-01", "2026-10-31", null, null, 51))
                .isInstanceOf(com.sellerdesk.common.error.FieldValidationException.class);
        assertThatThrownBy(() -> service.sales("2026-01-01", "2026-10-31", "day"))
                .isInstanceOf(com.sellerdesk.common.error.FieldValidationException.class);

        when(repository.run(anyString(), any())).thenThrow(new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE,
                "ANALYTICS_TIMEOUT", "too long"));
        assertThatThrownBy(() -> service.couriers("2026-09-01", "2026-09-30"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).getCode()).isEqualTo("ANALYTICS_TIMEOUT"));
    }
}
