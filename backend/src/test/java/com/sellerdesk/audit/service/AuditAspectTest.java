package com.sellerdesk.audit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.sellerdesk.TestFixtures;
import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.model.AuditScope;
import com.sellerdesk.audit.repository.AuditLogRepository;
import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.common.security.TenantContext;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AuditAspectTest {

    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String SHOP_ID = new ObjectId().toHexString();
    private static final String USER_ID = new ObjectId().toHexString();

    private AuditLogRepository repository;
    private SimpleMeterRegistry meterRegistry;
    private AuditWriter writer;
    private AppProperties properties;

    @BeforeEach
    void setUp() {
        repository = mock(AuditLogRepository.class);
        meterRegistry = new SimpleMeterRegistry();
        writer = new AuditWriter(repository, meterRegistry);
        properties = TestFixtures.properties();

        TenantContext.setShopId(SHOP_ID);
        AppUserDetails user = new AppUserDetails(USER_ID, SHOP_ID, "owner@shop.com", "Rahim Owner",
                "hash", Role.SHOP_OWNER, Set.of(Permission.EXPENSE_MANAGE), true, 0);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void successfulCallWritesAuditEntryWithTenantContextAndRetention() throws Throwable {
        AuditAspect aspect = new AuditAspect(properties, writer, Runnable::run, CLOCK, meterRegistry);
        ProceedingJoinPoint pjp = joinPoint("createExpense", new Object[] { "exp-1", "secret123" }, "saved-exp-1");

        Object out = aspect.around(pjp);
        assertThat(out).isEqualTo("saved-exp-1");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).insert(captor.capture());
        AuditLog saved = captor.getValue();
        assertThat(saved.getShopId()).isEqualTo(SHOP_ID);
        assertThat(saved.getScope()).isEqualTo(AuditScope.SHOP);
        assertThat(saved.getAction()).isEqualTo(AuditAction.EXPENSE_CREATED);
        assertThat(saved.getTargetType()).isEqualTo("EXPENSE");
        assertThat(saved.getTargetId()).isEqualTo("saved-exp-1");
        assertThat(saved.getActorId()).isEqualTo(USER_ID);
        assertThat(saved.getActorName()).isEqualTo("Rahim Owner");
        assertThat(saved.getActorRole()).isEqualTo("SHOP_OWNER");
        assertThat(saved.getDetails()).containsEntry("password", AuditRedactor.REDACTED);
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(365)));
    }

    @Test
    void throwingMethodWritesNothingAndPropagatesException() throws Throwable {
        AuditAspect aspect = new AuditAspect(properties, writer, Runnable::run, CLOCK, meterRegistry);
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        whenSignature(pjp, "createExpense", new Object[] { "exp-1", "secret" });
        whenProceedThrows(pjp, new IllegalStateException("boom"));

        assertThatThrownBy(() -> aspect.around(pjp))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");
        verify(repository, never()).insert(any());
    }

    @Test
    void transactionSynchronizationWritesOnlyOnCommitNotRollback() throws Throwable {
        AuditAspect aspect = new AuditAspect(properties, writer, Runnable::run, CLOCK, meterRegistry);
        TransactionSynchronizationManager.initSynchronization();
        try {
            ProceedingJoinPoint pjp = joinPoint("createExpense", new Object[] { "exp-1", "x" }, "id-1");
            aspect.around(pjp);
            verify(repository, never()).insert(any());

            List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
            assertThat(syncs).hasSize(1);
            // Simulate rollback: afterCompletion(ROLLED_BACK), afterCommit never called.
            syncs.get(0).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            verify(repository, never()).insert(any());

            // Simulate commit on a second call.
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.initSynchronization();
            aspect.around(joinPoint("createExpense", new Object[] { "exp-2", "x" }, "id-2"));
            TransactionSynchronizationManager.getSynchronizations().get(0).afterCommit();
            verify(repository).insert(any());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void writerFailureDoesNotBreakMainCallAndIncrementsCounter() throws Throwable {
        doThrow(new RuntimeException("mongo down")).when(repository).insert(any());
        AuditAspect aspect = new AuditAspect(properties, writer, Runnable::run, CLOCK, meterRegistry);
        ProceedingJoinPoint pjp = joinPoint("createExpense", new Object[] { "exp-1", "x" }, "ok");

        Object out = aspect.around(pjp);
        assertThat(out).isEqualTo("ok");
        assertThat(meterRegistry.counter("audit.write.failed").count()).isEqualTo(1.0);
    }

    @Test
    void fullExecutorQueueDropsEntryAndIncrementsCounter() throws Throwable {
        Executor rejecting = cmd -> {
            throw new RejectedExecutionException("full");
        };
        AuditAspect aspect = new AuditAspect(properties, writer, rejecting, CLOCK, meterRegistry);
        ProceedingJoinPoint pjp = joinPoint("createExpense", new Object[] { "exp-1", "x" }, "ok");

        Object out = aspect.around(pjp);
        assertThat(out).isEqualTo("ok");
        verify(repository, never()).insert(any());
        assertThat(meterRegistry.counter("audit.dropped").count()).isEqualTo(1.0);
    }

    @Test
    void badSpelLeavesFieldEmptyAndStillWrites() throws Throwable {
        AuditAspect aspect = new AuditAspect(properties, writer, Runnable::run, CLOCK, meterRegistry);
        ProceedingJoinPoint pjp = joinPoint("brokenSpel", new Object[] { "arg1" }, "res1");

        Object out = aspect.around(pjp);
        assertThat(out).isEqualTo("res1");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).insert(captor.capture());
        assertThat(captor.getValue().getTargetId()).isNull();
        assertThat(captor.getValue().getAction()).isEqualTo(AuditAction.EXPENSE_UPDATED);
    }

    @Test
    void mainCallReturnsWithoutWaitingForSlowWriter() throws Throwable {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AuditWriter slowWriter = new AuditWriter(repository, meterRegistry) {
                @Override
                public void insert(AuditLog entry) {
                    started.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                    }
                    super.insert(entry);
                    finished.countDown();
                }
            };
            AuditAspect aspect = new AuditAspect(properties, slowWriter, executor, CLOCK, meterRegistry);
            ProceedingJoinPoint pjp = joinPoint("createExpense", new Object[] { "exp-1", "x" }, "fast-result");

            Object out = aspect.around(pjp);
            assertThat(out).isEqualTo("fast-result");
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            // Aspect already returned while writer is still blocked on release latch.
            verify(repository, never()).insert(any());

            release.countDown();
            assertThat(finished.await(2, TimeUnit.SECONDS)).isTrue();
            verify(repository).insert(any());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void disabledPropertySkipsAuditing() throws Throwable {
        AppProperties disabled = new AppProperties(properties.appUrl(), properties.jwt(), properties.mail(),
                properties.refreshCookie(), new AppProperties.Audit(false, Duration.ofDays(365), 1000),
                properties.risk());
        AuditAspect aspect = new AuditAspect(disabled, writer, Runnable::run, CLOCK, meterRegistry);
        ProceedingJoinPoint pjp = joinPoint("createExpense", new Object[] { "exp-1", "x" }, "ok");

        assertThat(aspect.around(pjp)).isEqualTo("ok");
        verify(repository, never()).insert(any());
    }

    private static ProceedingJoinPoint joinPoint(String methodName, Object[] args, Object result) throws Throwable {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        whenSignature(pjp, methodName, args);
        org.mockito.Mockito.when(pjp.proceed()).thenReturn(result);
        return pjp;
    }

    private static void whenSignature(ProceedingJoinPoint pjp, String methodName, Object[] args)
            throws NoSuchMethodException {
        Method method = switch (methodName) {
            case "createExpense" -> SampleTarget.class.getMethod("createExpense", String.class, String.class);
            case "brokenSpel" -> SampleTarget.class.getMethod("brokenSpel", String.class);
            default -> throw new IllegalArgumentException(methodName);
        };
        MethodSignature sig = mock(MethodSignature.class);
        org.mockito.Mockito.when(sig.getMethod()).thenReturn(method);
        org.mockito.Mockito.when(pjp.getSignature()).thenReturn(sig);
        org.mockito.Mockito.when(pjp.getArgs()).thenReturn(args);
        org.mockito.Mockito.when(pjp.getTarget()).thenReturn(new SampleTarget());
    }

    private static void whenProceedThrows(ProceedingJoinPoint pjp, RuntimeException ex) throws Throwable {
        org.mockito.Mockito.when(pjp.proceed()).thenThrow(ex);
    }

    static class SampleTarget {
        @Audited(action = AuditAction.EXPENSE_CREATED, targetType = "EXPENSE", targetId = "#result",
                details = {"password=#secret"})
        public String createExpense(String id, String secret) {
            return id;
        }

        @Audited(action = AuditAction.EXPENSE_UPDATED, targetType = "EXPENSE", targetId = "#missing.foo()")
        public String brokenSpel(String id) {
            return id;
        }
    }
}
