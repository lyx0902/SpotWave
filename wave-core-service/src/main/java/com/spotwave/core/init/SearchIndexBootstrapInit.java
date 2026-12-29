package com.spotwave.core.init;

import com.spotwave.core.search.SearchProperties;
import com.spotwave.core.search.SpotWaveSearchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Ensures Elasticsearch IK + geo_point index mappings exist at startup before any incremental writes
 * can trigger ES dynamic auto-mapping (Phase 3A).
 */
@Slf4j
@Order(25)
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "spotwave.init", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SearchIndexBootstrapInit implements ApplicationRunner {

    private final SearchProperties searchProperties;
    private final SpotWaveSearchService searchService;

    @Override
    public void run(ApplicationArguments args) {
        if (!searchProperties.isEnabled()) {
            return;
        }
        try {
            boolean ready = searchService.ensureIndicesInitialized();
            log.info("SpotWave SearchIndexBootstrapInit finished: esIndicesReady={}", ready);
        } catch (Exception ex) {
            log.warn("SpotWave SearchIndexBootstrapInit skipped (ES unavailable, fallback active): {}", ex.getMessage());
        }
    }
}
