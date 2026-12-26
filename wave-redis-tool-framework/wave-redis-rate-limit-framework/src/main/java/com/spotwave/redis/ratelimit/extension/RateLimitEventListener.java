package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.model.RateLimitEvent;

/**
 * Extension point notified on rate-limit decisions for auditing, metrics, and alerting.
 */
public interface RateLimitEventListener {

    void onDecision(RateLimitEvent event);
}
