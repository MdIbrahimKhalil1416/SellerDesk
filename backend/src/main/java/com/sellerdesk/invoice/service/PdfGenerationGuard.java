package com.sellerdesk.invoice.service;

import com.sellerdesk.common.error.BusinessRuleException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * At most {@value #MAX_CONCURRENT} PDFs are generated at the same time on this instance
 * (docs/modules/INVOICE.md §6.2). Building a 50-page PDF is CPU work; without a limit, a burst of
 * bulk prints would slow every other request on a small server. A request waits up to
 * {@value #WAIT_SECONDS} s for a free slot, then gets {@code 503 PDF_BUSY}.
 */
@Component
public class PdfGenerationGuard {

    static final int MAX_CONCURRENT = 4;
    static final int WAIT_SECONDS = 5;

    private final Semaphore slots;
    private final long waitMillis;

    public PdfGenerationGuard() {
        this(MAX_CONCURRENT, WAIT_SECONDS * 1000L);
    }

    PdfGenerationGuard(int permits, long waitMillis) {
        this.slots = new Semaphore(permits, true);
        this.waitMillis = waitMillis;
    }

    public <T> T run(Supplier<T> work) {
        boolean acquired;
        try {
            acquired = slots.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            acquired = false;
        }
        if (!acquired) {
            throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "PDF_BUSY",
                    "Many documents are being printed right now. Try again in a moment");
        }
        try {
            return work.get();
        } finally {
            slots.release();
        }
    }
}
