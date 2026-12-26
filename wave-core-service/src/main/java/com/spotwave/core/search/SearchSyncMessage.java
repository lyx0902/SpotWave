package com.spotwave.core.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Kafka incremental synchronization event for MySQL -> Elasticsearch (U5).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchSyncMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * SHOP or BLOG.
     */
    private String entityType;

    /**
     * UPSERT or DELETE.
     */
    private String action;

    private Long entityId;
    private Long timestamp;
}
