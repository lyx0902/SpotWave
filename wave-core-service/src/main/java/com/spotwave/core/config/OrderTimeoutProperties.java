package com.spotwave.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for U2 order payment callback signing and 15-minute auto-timeout closure.
 */
@Data
@Component
@ConfigurationProperties(prefix = "spotwave.order-timeout")
public class OrderTimeoutProperties {

    private boolean enabled = true;
    private long timeoutMinutes = 15L;
    private String paymentCallbackSecret = "spotwave-pay-hmac-secret-2026";
    private long maxCallbackSkewSeconds = 300L;
    private boolean simulatePayEnabled = true;
    private boolean strictSecretValidation = false;
}
