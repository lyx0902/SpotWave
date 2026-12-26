package com.spotwave.redisson.delay.core;

/**
 * Consumer contract for handling expired messages popped from a partitioned Redisson delay queue.
 */
public interface ConsumerTask {

    /**
     * Logical delay queue topic name (without partition suffix).
     */
    String topic();

    /**
     * Processes one expired payload string.
     */
    void execute(String content);
}
