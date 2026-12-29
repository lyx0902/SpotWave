package com.spotwave.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Security, OTP exposure, RBAC bootstrap, and CORS configuration for SpotWave.
 */
@Data
@Component
@ConfigurationProperties(prefix = "spotwave.auth")
public class SpotWaveAuthProperties {

    /**
     * Only echo plaintext SMS verification codes in HTTP responses when explicitly enabled for local dev/testing.
     */
    private boolean devReturnSmsCode = false;

    /**
     * Per-phone minimum interval between SMS OTP issues.
     */
    private long smsCooldownSeconds = 60L;

    /**
     * Bootstrap ADMIN user IDs (default includes seeded VIP8 test admin 1000).
     */
    private Set<Long> adminUserIds = new LinkedHashSet<>(List.of(1000L));

    /**
     * Bootstrap MERCHANT user IDs (default includes seeded VIP5 test merchant 1001).
     */
    private Set<Long> merchantUserIds = new LinkedHashSet<>(List.of(1001L));

    /**
     * Explicit CORS origin allowlist (replaces wildcard '*' + allowCredentials(true)).
     */
    private List<String> corsAllowedOrigins = new ArrayList<>(List.of(
            "http://localhost:5173",
            "http://127.0.0.1:5173",
            "http://localhost:8080",
            "http://127.0.0.1:8080",
            "http://127.0.0.1:15173"
    ));

    public String resolveRole(Long userId) {
        if (userId == null) {
            return "USER";
        }
        if (adminUserIds != null && adminUserIds.contains(userId)) {
            return "ADMIN";
        }
        if (merchantUserIds != null && merchantUserIds.contains(userId)) {
            return "MERCHANT";
        }
        return "USER";
    }
}
