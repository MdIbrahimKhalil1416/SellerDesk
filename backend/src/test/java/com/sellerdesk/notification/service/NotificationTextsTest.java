package com.sellerdesk.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Money and texts from integer poisha, the same format as the app. */
class NotificationTextsTest {

    @Test
    void takaFromPoishaWithIndianGrouping() {
        assertThat(NotificationTexts.taka(0)).isEqualTo("৳0");
        assertThat(NotificationTexts.taka(50_000)).isEqualTo("৳500");
        assertThat(NotificationTexts.taka(125_050)).isEqualTo("৳1,250.50");
        assertThat(NotificationTexts.taka(12_345_678)).isEqualTo("৳1,23,456.78");
        assertThat(NotificationTexts.taka(1_234_567_805)).isEqualTo("৳1,23,45,678.05");
        assertThat(NotificationTexts.taka(-6_050)).isEqualTo("−৳60.50");
        assertThat(NotificationTexts.taka(-50_000)).isEqualTo("−৳500");
    }

    @Test
    void pluralsDaysAndLimits() {
        assertThat(NotificationTexts.count(1, "order")).isEqualTo("1 order");
        assertThat(NotificationTexts.count(2, "order")).isEqualTo("2 orders");
        assertThat(NotificationTexts.count(0, "order")).isEqualTo("0 orders");
        assertThat(NotificationTexts.day(LocalDate.of(2026, 11, 28))).isEqualTo("28 Nov");
        assertThat(NotificationTexts.limit("abcdef", 4)).isEqualTo("abc…");
        assertThat(NotificationTexts.limit("abc", 4)).isEqualTo("abc");
    }
}
