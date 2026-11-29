package com.sellerdesk.courier.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sellerdesk.common.model.DeliveryZone;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.provider.mock.MockFees;
import org.junit.jupiter.api.Test;

/** Expected courier payout per shipment and the mock's fees (docs/modules/COD.md §2). Integers only. */
class CodPayoutTest {

    @Test
    void deliveredIsCollectedMinusChargeMinusCodFee() {
        // COD ৳1,250 inside Dhaka: 125000 − 6000 − 1250 = 117750 (৳1,177.50).
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 125_000, 125_000L, 6_000L, 1_250L, null)).isEqualTo(117_750);
        // Outside Dhaka, ৳600: 60000 − 12000 − 600 = 47400.
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 60_000, 60_000L, 12_000L, 600L, null)).isEqualTo(47_400);
    }

    @Test
    void deliveredWithoutCollectedAmountUsesTheCodAmount() {
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 50_000, null, 6_000L, 500L, null)).isEqualTo(43_500);
    }

    @Test
    void partialDeliveryUsesWhatTheCourierCollected() {
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 125_000, 124_500L, 6_000L, 1_245L, null)).isEqualTo(117_255);
    }

    @Test
    void returnedIsMinusTheReturnFeeOnly() {
        assertThat(CodPayout.expected(ShipmentStatus.RETURNED, 125_000, null, 6_000L, null, 6_000L)).isEqualTo(-6_000);
    }

    @Test
    void aSmallCodWithHighChargesIsNegative() {
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 10_000, 10_000L, 12_000L, 100L, null)).isEqualTo(-2_100);
    }

    @Test
    void missingFeesOrUnfinishedStatusGiveNoPayout() {
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 50_000, 50_000L, null, 500L, null)).isNull();
        assertThat(CodPayout.expected(ShipmentStatus.DELIVERED, 50_000, 50_000L, 6_000L, null, null)).isNull();
        assertThat(CodPayout.expected(ShipmentStatus.RETURNED, 50_000, null, null, null, null)).isNull();
        assertThat(CodPayout.expected(ShipmentStatus.IN_TRANSIT, 50_000, null, 6_000L, 500L, 6_000L)).isNull();
    }

    @Test
    void overflowFailsInsteadOfWrapping() {
        assertThatThrownBy(() -> CodPayout.expected(ShipmentStatus.DELIVERED, 0, Long.MIN_VALUE, 1L, 0L, null))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void mockFeesAreDeterministicIntegers() {
        assertThat(MockFees.courierCharge(DeliveryZone.INSIDE_DHAKA)).isEqualTo(6_000);
        assertThat(MockFees.courierCharge(DeliveryZone.OUTSIDE_DHAKA)).isEqualTo(12_000);
        assertThat(MockFees.courierCharge(null)).isEqualTo(12_000);
        assertThat(MockFees.returnFee(DeliveryZone.INSIDE_DHAKA)).isEqualTo(6_000);
        // 1 % rounded half up with integer division.
        assertThat(MockFees.codFee(125_000)).isEqualTo(1_250);
        assertThat(MockFees.codFee(125_049)).isEqualTo(1_250);
        assertThat(MockFees.codFee(125_050)).isEqualTo(1_251);
        assertThat(MockFees.codFee(0)).isZero();
        assertThat(MockFees.codFee(49)).isZero();
        assertThat(MockFees.codFee(50)).isOne();
    }
}
