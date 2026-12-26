package com.spotwave.ai.audit;

import com.spotwave.ai.model.AiChatResponseVo;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * AOP governance aspect recording latency, tools called, RAG hits, and failure audit logs for AI calls (U6).
 */
@Slf4j
@Aspect
public class AiAuditAspect {

    private final MeterRegistry meterRegistry;
    private final List<String> auditRecords = new CopyOnWriteArrayList<>();

    public AiAuditAspect(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Around("@annotation(auditLog)")
    public Object aroundAiCall(ProceedingJoinPoint joinPoint, AiAuditLog auditLog) throws Throwable {
        long start = System.nanoTime();
        String outcome = "success";
        String tools = "[]";
        try {
            Object res = joinPoint.proceed();
            if (res instanceof AiChatResponseVo vo && vo.getToolsInvoked() != null) {
                tools = vo.getToolsInvoked().toString();
            }
            return res;
        } catch (Throwable ex) {
            outcome = "error";
            throw ex;
        } finally {
            long elapsedNanos = System.nanoTime() - start;
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            String entry = String.format("[SPOTWAVE-AI-AUDIT] action=%s outcome=%s latencyMs=%d tools=%s",
                    auditLog.action(), outcome, elapsedMs, tools);
            auditRecords.add(entry);
            if (auditRecords.size() > 300) {
                auditRecords.remove(0);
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
        return Collections.unmodifiableList(auditRecords);
    }
}
