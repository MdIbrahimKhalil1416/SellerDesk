package com.sellerdesk.customer.service;

import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.phone.BdPhone;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.util.Normalize;
import com.sellerdesk.customer.dto.RiskPreviewRequest;
import com.sellerdesk.customer.dto.RiskResponse;
import com.sellerdesk.customer.model.Customer;
import com.sellerdesk.customer.model.CustomerStats;
import com.sellerdesk.customer.model.RiskFlag;
import com.sellerdesk.customer.model.RiskFlagType;
import com.sellerdesk.order.model.RiskSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Loads customer stats and shop-only order counts, then delegates to {@link RiskCalculator}
 * (docs/modules/RISK.md §5, §7).
 */
@Service
@RequiredArgsConstructor
public class RiskService {

    private final CustomerService customerService;
    private final CustomerOrderRiskLookup orderRiskLookup;
    private final AppProperties properties;
    private final CurrentUser currentUser;
    private final Clock clock;

    /** Live order-create preview (ORDER_CREATE). Unknown phone returns new-customer score, not 404. */
    public RiskResponse preview(RiskPreviewRequest request) {
        String shopId = currentUser.shopId();
        String customerId = Normalize.trimToNull(request.customerId());
        String phone = Normalize.trimToNull(request.phone());
        if (customerId == null && phone == null) {
            throw new FieldValidationException("customerId", "send customerId or phone");
        }

        Customer customer;
        if (customerId != null) {
            customer = customerService.loadInShop(customerId);
        } else {
            String normalized = BdPhone.tryNormalize(phone)
                    .orElseThrow(() -> new FieldValidationException("phone", BdPhone.INVALID_MESSAGE));
            customer = customerService.findByNormalizedPhone(normalized).orElse(null);
        }
        return evaluate(shopId, customer, request.codAmount(), request.advancePaid());
    }

    /** Risk summary on a customer detail page (CUSTOMER_VIEW; no COD amounts). */
    public RiskResponse forCustomer(String customerId) {
        String shopId = currentUser.shopId();
        Customer customer = customerService.loadInShop(customerId);
        return evaluate(shopId, customer, null, null);
    }

    /** Snapshot recorded on a new order at creation time (ORDER_CREATE). */
    public RiskSnapshot snapshotForOrder(String shopId, String customerId, long codAmount, long advancePaid) {
        Customer customer = customerId == null ? null : customerService.loadInShop(customerId);
        RiskResponse response = evaluate(shopId, customer, codAmount, advancePaid);
        return RiskCalculator.toSnapshot(response, properties.risk());
    }

    private RiskResponse evaluate(String shopId, Customer customer, Long codAmount, Long advancePaid) {
        Instant now = Instant.now(clock);
        AppProperties.Risk config = properties.risk();
        if (customer == null) {
            return RiskCalculator.evaluate(RiskInputs.forNewCustomer(codAmount, advancePaid), config, now);
        }

        Instant cutoff = now.minus(config.recentReturnDays(), ChronoUnit.DAYS);
        CustomerOrderRiskLookup.Signals signals = orderRiskLookup.countSignals(shopId, customer.getId(), cutoff);
        Integer recentDays = signals.latestRecentReturnAt() == null ? null
                : (int) Math.max(0L, ChronoUnit.DAYS.between(signals.latestRecentReturnAt(), now));

        CustomerStats stats = customer.getStats() != null ? customer.getStats() : CustomerStats.empty();
        RiskFlag flagObj = customer.getRiskFlag();
        RiskFlagType flag = flagObj != null && flagObj.getFlag() != null ? flagObj.getFlag() : RiskFlagType.NONE;
        String flagReason = flagObj != null ? flagObj.getReason() : null;

        RiskInputs inputs = new RiskInputs(
                stats.totalOrders(),
                stats.deliveredOrders(),
                stats.returnedOrders(),
                stats.cancelledOrders(),
                signals.openOrders(),
                recentDays,
                codAmount,
                advancePaid,
                flag,
                flagReason);
        return RiskCalculator.evaluate(inputs, config, now);
    }
}
