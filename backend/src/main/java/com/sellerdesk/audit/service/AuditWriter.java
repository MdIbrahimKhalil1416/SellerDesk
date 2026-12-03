package com.sellerdesk.audit.service;

import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.repository.AuditLogRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Persists an {@link AuditLog} entry asynchronously and swallows any failure so audit writes
 * never affect the main operation (docs/modules/AUDIT.md §4, §9).
 */
@Slf4j
@Service
public class AuditWriter {

    private final AuditLogRepository repository;
    private final MeterRegistry meterRegistry;

    @Autowired
    public AuditWriter(AuditLogRepository repository, ObjectProvider<MeterRegistry> meterRegistry) {
        this(repository, meterRegistry.getIfAvailable());
    }

    AuditWriter(AuditLogRepository repository, MeterRegistry meterRegistry) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
    }

    public void insert(AuditLog entry) {
        try {
            repository.insert(entry);
        } catch (Exception e) {
            // Never log details or arguments (AUDIT.md §4, §6).
            log.warn("Audit write failed: {}", entry.getAction(), e);
            if (meterRegistry != null) {
                meterRegistry.counter("audit.write.failed").increment();
            }
        }
    }
}
