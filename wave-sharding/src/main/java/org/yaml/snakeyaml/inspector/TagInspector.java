package org.yaml.snakeyaml.inspector;

import org.yaml.snakeyaml.nodes.Tag;

/**
 * Compatibility bridge for SnakeYAML 2.x {@code TagInspector} when SnakeYAML 1.33
 * is pinned for ShardingSphere 5.3.2 under Spring Boot 3.5.4.
 */
@FunctionalInterface
public interface TagInspector {

    /**
     * Checks whether a global YAML tag is permitted during deserialization.
     */
    boolean isGlobalTagAllowed(Tag tag);
}
