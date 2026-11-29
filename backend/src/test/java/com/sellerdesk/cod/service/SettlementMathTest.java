package com.sellerdesk.cod.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.cod.model.Payment;
import com.sellerdesk.cod.model.PaymentMethod;
import com.sellerdesk.cod.model.SettlementItem;
import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.courier.model.ShipmentStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Settlement totals and status (docs/modules/COD.md §2, §4). */
class SettlementMathTest {

    private static SettlementItem item(ShipmentStatus outcome, long payout) {
        return new SettlementItem("s", "o", "SD-1", "MCK1", outcome, 0, null, null, null, null, payout, Instant.EPOCH);
    }

    private static Payment payment(long amount) {
        return new Payment(amount, Instant.EPOCH, PaymentMethod.BKASH, null, "r", "u", "U", Instant.EPOCH);
    }

    @Test
    void expectedIsTheSignedSumDeliveredMinusReturned() {
        // 117750 + 59400 + 47400 − 6000 = 218550
        assertThat(SettlementMath.expected(List.of(item(ShipmentStatus.DELIVERED, 117_750), item(ShipmentStatus.DELIVERED, 59_400),
                item(ShipmentStatus.DELIVERED, 47_400), item(ShipmentStatus.RETURNED, -6_000)))).isEqualTo(218_550);
    }

    @Test
    void differenceIsReceivedMinusExpected() {
        assertThat(SettlementMath.difference(218_050, 218_550)).isEqualTo(-500);
        assertThat(SettlementMath.difference(218_550, 218_550)).isZero();
        assertThat(SettlementMath.difference(219_000, 218_550)).isEqualTo(450);
        assertThat(SettlementMath.received(List.of(payment(100_000), payment(118_550)))).isEqualTo(218_550);
    }

    @Test
    void statusFollowsTheAmounts() {
        assertThat(SettlementMath.statusFromAmounts(false, 0, 1_000)).isEqualTo(SettlementStatus.PENDING);
        assertThat(SettlementMath.statusFromAmounts(true, 999, 1_000)).isEqualTo(SettlementStatus.PARTIAL);
        assertThat(SettlementMath.statusFromAmounts(true, 1_000, 1_000)).isEqualTo(SettlementStatus.SETTLED);
        // Overpayment: settled, the positive difference shows it.
        assertThat(SettlementMath.statusFromAmounts(true, 1_001, 1_000)).isEqualTo(SettlementStatus.SETTLED);
    }
}
