package com.spotwave.core.search;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for U5 Elasticsearch hybrid full-text & GEO search.
 */
@Data
@Component
@ConfigurationProperties(prefix = "spotwave.search.es")
public class SearchProperties {

    private boolean enabled = true;
    private String uri = "http://127.0.0.1:9200";
    private String shopIndex = "spotwave_shop";
    private String blogIndex = "spotwave_blog";
    private String syncTopic = "spotwave-search-sync";
    private int timeoutSeconds = 5;
    private String username = "";
    private String password = "";
    private String apiKey = "";
}
