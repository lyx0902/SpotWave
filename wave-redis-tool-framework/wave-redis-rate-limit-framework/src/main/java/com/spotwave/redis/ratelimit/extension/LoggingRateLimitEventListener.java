package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.model.RateLimitEvent;
import lombok.extern.slf4j.Slf4j;

/**
 * Default SLF4J event listener recording rate limit denials and metrics hooks.
 */
@Slf4j
public class LoggingRateLimitEventListener implements RateLimitEventListener {

    @Override
    public void onDecision(RateLimitEvent event) {
        if (!event.isAllowed()) {
            log.warn("RateLimit rejected: scene={}, dimension={}, subject={}, algorithm={}, effectiveLimit={}, retryAfterMs={}, reason={}",
                    event.getScene(), event.getDimension(), event.getSubjectKey(), event.getAlgorithm(),
                    event.getEffectiveLimit(), event.getRetryAfterMs(), event.getReason());
        }
    }
}
