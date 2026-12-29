package com.spotwave.ai.audit;

import com.spotwave.ai.model.AiChatResponseVo;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AOP governance aspect recording latency, tools called, RAG hits, and failure audit logs for AI calls (U6).
 */
@Slf4j
@Aspect
public class AiAuditAspect {

    private static final int MAX_AUDIT_RECORDS = 300;

    private final MeterRegistry meterRegistry;
    private final ConcurrentLinkedDeque<String> auditRecords = new ConcurrentLinkedDeque<>();
    private final AtomicInteger auditSize = new AtomicInteger(0);

    public AiAuditAspect(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Around("@annotation(auditLog)")
    public Object aroundAiCall(ProceedingJoinPoint joinPoint, AiAuditLog auditLog) throws Throwable {
        long start = System.nanoTime();
        String outcome = "success";
        String tools = "[]";
        String reason = "none";
        String source = "-";
        try {
            Object res = joinPoint.proceed();
            if (res instanceof AiChatResponseVo vo) {
                if (vo.getToolsInvoked() != null) tools = vo.getToolsInvoked().toString();
                source = vo.getProvider() + "/" + vo.getModel();
                if (vo.getFallbackReason() != null) {
                    reason = vo.getFallbackReason();
                    outcome = "NO_KEY".equals(reason) ? "local" : "fallback";
                }
            }
            return res;
        } catch (Throwable ex) {
            outcome = "error";
            throw ex;
        } finally {
            long elapsedNanos = System.nanoTime() - start;
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            String entry = String.format("[SPOTWAVE-AI-AUDIT] action=%s outcome=%s latencyMs=%d source=%s fallback=%s tools=%s",
                    auditLog.action(), outcome, elapsedMs, source, reason, tools).replaceAll("[\\r\\n]", "_");
            auditRecords.addLast(entry);
            if (auditSize.incrementAndGet() > MAX_AUDIT_RECORDS) {
                if (auditRecords.pollFirst() != null) {
                    auditSize.decrementAndGet();
                }
            }
            log.info(entry);

            if (meterRegistry != null) {
                Counter.builder("spotwave_ai_request_total")
                        .tag("action", auditLog.action())
                        .tag("outcome", outcome)
                        .register(meterRegistry)
                        .increment();
                Timer.builder("spotwave_ai_latency_seconds")
                        .tag("action", auditLog.action())
                        .tag("outcome", outcome)
                        .register(meterRegistry)
                        .record(elapsedNanos, TimeUnit.NANOSECONDS);
            }
        }
    }

    public List<String> getRecentAuditRecords() {
        return List.copyOf(auditRecords);
    }
}
