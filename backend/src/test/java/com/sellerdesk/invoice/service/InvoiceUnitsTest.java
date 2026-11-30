package com.sellerdesk.invoice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.common.storage.CloudinaryProperties;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Taka, dates, logo URLs and the load guard (docs/modules/INVOICE.md §5, §6.2, §7). */
class InvoiceUnitsTest {

    @Test
    void takaUsesIndianGroupingAndDecimalsOnlyWhenNeeded() {
        assertThat(Taka.format(0)).isEqualTo("৳0");
        assertThat(Taka.format(5)).isEqualTo("৳0.05");
        assertThat(Taka.format(45_000)).isEqualTo("৳450");
        assertThat(Taka.format(45_050)).isEqualTo("৳450.50");
        assertThat(Taka.format(100_000)).isEqualTo("৳1,000");
        assertThat(Taka.format(10_000_000)).isEqualTo("৳1,00,000");
        assertThat(Taka.format(12_345_678)).isEqualTo("৳1,23,456.78");
        assertThat(Taka.format(100_000_000_00L)).isEqualTo("৳10,00,00,000");
        assertThat(Taka.format(-6_050)).isEqualTo("−৳60.50");
        assertThat(Taka.deduction(10_000)).isEqualTo("−৳100");
        assertThat(Taka.deduction(0)).isEqualTo("৳0");
    }

    @Test
    void datesAreDhakaDates() {
        assertThat(PdfBlocks.date(Instant.parse("2026-11-29T19:30:00Z"))).isEqualTo("30 Nov 2026");
        assertThat(PdfBlocks.date(Instant.parse("2026-11-29T17:59:00Z"))).isEqualTo("29 Nov 2026");
        assertThat(PdfBlocks.dateTime(Instant.parse("2026-11-30T08:05:00Z"))).isEqualTo("30 Nov 2026 14:05");
    }

    @Test
    void onlyOurCloudinaryLogosAreFetchedAsSmallPngs() {
        String prefix = CloudinaryLogoFetcher.prefixOf("cloudinary://key:secret@shop-cloud");
        assertThat(prefix).isEqualTo("https://res.cloudinary.com/shop-cloud/image/upload/");
        assertThat(CloudinaryLogoFetcher.derivedUrl(
                "https://res.cloudinary.com/shop-cloud/image/upload/v17/sellerdesk/abc/logo/x1.webp", prefix))
                .isEqualTo("https://res.cloudinary.com/shop-cloud/image/upload/c_limit,w_400,h_160/v17/sellerdesk/abc/logo/x1.png");
        // Another account, another host, tricks, no Cloudinary at all: never fetched.
        assertThat(CloudinaryLogoFetcher.derivedUrl("https://res.cloudinary.com/other/image/upload/v1/x.png", prefix)).isNull();
        assertThat(CloudinaryLogoFetcher.derivedUrl("http://169.254.169.254/latest/meta-data", prefix)).isNull();
        assertThat(CloudinaryLogoFetcher.derivedUrl(prefix + "../../x.png", prefix)).isNull();
        assertThat(CloudinaryLogoFetcher.derivedUrl(prefix + "v1/x.png?redirect=evil", prefix)).isNull();
        assertThat(CloudinaryLogoFetcher.derivedUrl(null, prefix)).isNull();
        assertThat(CloudinaryLogoFetcher.prefixOf(null)).isNull();
        assertThat(CloudinaryLogoFetcher.prefixOf("cloudinary://k:s@evil.com/x")).isNull();

        CloudinaryLogoFetcher fetcher = new CloudinaryLogoFetcher(new CloudinaryProperties(null, false));
        assertThat(fetcher.fetch("https://res.cloudinary.com/shop-cloud/image/upload/v1/x.png")).isEmpty();
    }

    @Test
    void theGuardRefusesWithPdfBusyWhenAllSlotsAreTaken() throws Exception {
        PdfGenerationGuard guard = new PdfGenerationGuard(1, 50);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread busy = new Thread(() -> guard.run(() -> {
            inside.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        busy.start();
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> guard.run(() -> "pdf"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> {
                    assertThat(((BusinessRuleException) e).getCode()).isEqualTo("PDF_BUSY");
                    assertThat(((BusinessRuleException) e).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
        release.countDown();
        busy.join();
        assertThat(guard.run(() -> "pdf")).isEqualTo("pdf");
    }
}
