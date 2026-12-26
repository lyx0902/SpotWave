package com.spotwave.ai.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks AI assistant invocations for structured AOP audit logging and Micrometer telemetry (U6).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AiAuditLog {

    String action() default "ai_chat";
}
