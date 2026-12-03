package com.sellerdesk.audit.service;

import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.model.AuditScope;
import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.TenantContext;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.Order;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Intercepts {@link Audited} service methods and records immutable {@link AuditLog} entries after
 * the method succeeds and any surrounding transaction commits (docs/modules/AUDIT.md §4).
 *
 * <p>Ordered outside {@code @Transactional} ({@code HIGHEST_PRECEDENCE + 10}) so normal return
 * implies commit for declarative transactions as well as {@code TransactionRunner}.
 */
@Slf4j
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuditAspect {

    private static final ExpressionParser SPEL = new SpelExpressionParser();
    private static final ParameterNameDiscoverer PARAM_NAMES = new DefaultParameterNameDiscoverer();

    private final AppProperties properties;
    private final AuditWriter writer;
    private final Executor auditExecutor;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    @Autowired
    public AuditAspect(AppProperties properties,
                       AuditWriter writer,
                       @Qualifier("auditExecutor") Executor auditExecutor,
                       Clock clock,
                       ObjectProvider<MeterRegistry> meterRegistry) {
        this(properties, writer, auditExecutor, clock, meterRegistry.getIfAvailable());
    }

    AuditAspect(AppProperties properties, AuditWriter writer, Executor auditExecutor,
                Clock clock, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.writer = writer;
        this.auditExecutor = auditExecutor;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @Around("@annotation(com.sellerdesk.audit.service.Audited) || @annotation(com.sellerdesk.audit.service.Audited.List)")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        if (!properties.audit().enabled()) {
            return pjp.proceed();
        }
        Object result = pjp.proceed();

        List<AuditLog> entries = buildEntries(pjp, result);
        if (entries.isEmpty()) {
            return result;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submitAll(entries);
                }
            });
        } else {
            submitAll(entries);
        }
        return result;
    }

    private List<AuditLog> buildEntries(ProceedingJoinPoint pjp, Object result) {
        Method method = resolveMethod(pjp);
        Audited[] annotations = method.getAnnotationsByType(Audited.class);
        if (annotations.length == 0) {
            return List.of();
        }

        EvaluationContext ctx = evaluationContext(method, pjp.getArgs(), result);
        Actor actor = currentActor();
        String ip = currentClientIp();
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(properties.audit().retention());

        List<AuditLog> entries = new ArrayList<>(annotations.length);
        for (Audited audited : annotations) {
            if (!matchesCondition(audited, ctx)) {
                continue;
            }
            boolean platformAction = audited.action().isPlatformOnly();
            AuditScope scope = platformAction ? AuditScope.PLATFORM : AuditScope.SHOP;
            String shopId = resolveShopId(platformAction, audited, ctx);
            if (!platformAction && shopId == null) {
                log.warn("Skipping SHOP audit entry {} with missing TenantContext", audited.action());
                continue;
            }

            AuditLog entry = new AuditLog();
            entry.setShopId(shopId);
            entry.setScope(scope);
            entry.setAction(audited.action());
            entry.setTargetType(audited.targetType());
            entry.setTargetId(evalString(audited.targetId(), ctx, audited.action()));
            entry.setActorId(actor.id());
            entry.setActorName(actor.name());
            entry.setActorRole(actor.role());
            entry.setSummary(AuditRedactor.redactSummary(evalString(audited.summary(), ctx, audited.action())));
            Map<String, String> details = evalDetails(audited.details(), ctx, audited.action());
            if (!details.isEmpty()) {
                entry.setDetails(details);
            }
            entry.setIp(ip);
            entry.setCreatedAt(now);
            entry.setExpiresAt(expiresAt);
            entries.add(entry);
        }
        return entries;
    }

    private void submitAll(List<AuditLog> entries) {
        for (AuditLog entry : entries) {
            try {
                auditExecutor.execute(() -> writer.insert(entry));
            } catch (RejectedExecutionException e) {
                log.warn("Audit queue full; dropping {}", entry.getAction());
                if (meterRegistry != null) {
                    meterRegistry.counter("audit.dropped").increment();
                }
            }
        }
    }

    private static Method resolveMethod(ProceedingJoinPoint pjp) {
        MethodSignature sig = (MethodSignature) pjp.getSignature();
        Method method = sig.getMethod();
        if (method.getDeclaringClass().isInterface()) {
            try {
                return pjp.getTarget().getClass().getMethod(method.getName(), method.getParameterTypes());
            } catch (NoSuchMethodException ignored) {
                return method;
            }
        }
        return method;
    }

    private static EvaluationContext evaluationContext(Method method, Object[] args, Object result) {
        StandardEvaluationContext ctx = new StandardEvaluationContext();
        String[] names = PARAM_NAMES.getParameterNames(method);
        if (names != null) {
            for (int i = 0; i < names.length && i < args.length; i++) {
                ctx.setVariable(names[i], args[i]);
            }
        }
        ctx.setVariable("result", result);
        return ctx;
    }

    private static boolean matchesCondition(Audited audited, EvaluationContext ctx) {
        if (audited.condition().isBlank()) {
            return true;
        }
        try {
            Boolean matched = SPEL.parseExpression(audited.condition()).getValue(ctx, Boolean.class);
            return Boolean.TRUE.equals(matched);
        } catch (Exception e) {
            log.warn("Audit condition failed for {}: {}", audited.action(), e.getMessage());
            return false;
        }
    }

    private static String resolveShopId(boolean platformAction, Audited audited, EvaluationContext ctx) {
        if (!platformAction) {
            String shopId = TenantContext.getShopId();
            return shopId == null || shopId.isBlank() ? null : shopId;
        }
        if (!audited.shopId().isBlank()) {
            return evalString(audited.shopId(), ctx, audited.action());
        }
        String shopId = TenantContext.getShopId();
        return shopId == null || shopId.isBlank() ? null : shopId;
    }

    private static String evalString(String expr, EvaluationContext ctx, AuditAction action) {
        if (expr == null || expr.isBlank()) {
            return null;
        }
        try {
            Object val = SPEL.parseExpression(expr).getValue(ctx);
            if (val == null) {
                return null;
            }
            String s = String.valueOf(val).trim();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            log.warn("Audit SpEL failed for {}: {}", action, e.getMessage());
            return null;
        }
    }

    private static Map<String, String> evalDetails(String[] expressions, EvaluationContext ctx, AuditAction action) {
        if (expressions == null || expressions.length == 0) {
            return Map.of();
        }
        Map<String, String> raw = new LinkedHashMap<>();
        for (String pair : expressions) {
            int eq = pair.indexOf('=');
            if (eq <= 0 || eq == pair.length() - 1) {
                continue;
            }
            String key = pair.substring(0, eq).trim();
            String spel = pair.substring(eq + 1).trim();
            String value = evalString(spel, ctx, action);
            if (value != null) {
                raw.put(key, value);
            }
        }
        return AuditRedactor.redactDetails(raw);
    }

    private record Actor(String id, String name, String role) {
    }

    private static Actor currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return new Actor(SystemActor.SYSTEM_ID, "SellerDesk", null);
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof AppUserDetails u) {
            return new Actor(u.userId(), u.name(), u.role().name());
        }
        if (principal instanceof SystemActor s) {
            return new Actor(s.userId(), s.name(), null);
        }
        return new Actor(SystemActor.SYSTEM_ID, "SellerDesk", null);
    }

    private static String currentClientIp() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return null;
        }
        HttpServletRequest request = attrs.getRequest();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            String first = (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? null : remote;
    }
}
