package com.spotwave.idgen.core;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.idgen.model.WorkDataCenterId;

/**
 * Thread-safe 64-bit Snowflake distributed ID generator for SpotWave.
 * <p>
 * Layout: 1 sign bit (0) | 41-bit timestamp | 5-bit datacenterId | 5-bit workerId | 12-bit sequence.
 */
public class SnowflakeIdGenerator {

    private static final long WORKER_ID_BITS = 5L;
    private static final long DATACENTER_ID_BITS = 5L;
    private static final long SEQUENCE_BITS = 12L;

    public static final long MAX_WORKER_ID = ~(-1L << WORKER_ID_BITS);
    public static final long MAX_DATACENTER_ID = ~(-1L << DATACENTER_ID_BITS);
    private static final long SEQUENCE_MASK = ~(-1L << SEQUENCE_BITS);

    private static final long WORKER_ID_SHIFT = SEQUENCE_BITS;
    private static final long DATACENTER_ID_SHIFT = SEQUENCE_BITS + WORKER_ID_BITS;
    private static final long TIMESTAMP_LEFT_SHIFT = SEQUENCE_BITS + WORKER_ID_BITS + DATACENTER_ID_BITS;

    private final long epoch;
    private final long datacenterId;
    private final long workerId;
    private final long maxBackwardMs;

    private long sequence = 0L;
    private long lastTimestamp = -1L;

    public SnowflakeIdGenerator(WorkDataCenterId coordinates) {
        this(coordinates.getDatacenterId(), coordinates.getWorkerId(), 1704067200000L, 5L);
    }

    public SnowflakeIdGenerator(long datacenterId, long workerId, long epoch, long maxBackwardMs) {
        if (datacenterId < 0 || datacenterId > MAX_DATACENTER_ID) {
            throw new IllegalArgumentException("datacenterId must be in [0, " + MAX_DATACENTER_ID + "]");
        }
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("workerId must be in [0, " + MAX_WORKER_ID + "]");
        }
        this.datacenterId = datacenterId;
        this.workerId = workerId;
        this.epoch = epoch;
        this.maxBackwardMs = Math.max(0L, maxBackwardMs);
    }

    public synchronized long nextId() {
        long timestamp = currentTimeMillis();
        if (timestamp < epoch) {
            throw new SpotWaveFrameException(
                    BaseCode.ID_GENERATOR_ERROR,
                    "System clock (" + timestamp + ") is earlier than Snowflake epoch (" + epoch + "), refusing to generate ID"
            );
        }
        if (timestamp < lastTimestamp) {
            long offset = lastTimestamp - timestamp;
            if (offset <= maxBackwardMs) {
                timestamp = waitForNextMillis(lastTimestamp);
            } else {
                throw new SpotWaveFrameException(
                        BaseCode.ID_GENERATOR_ERROR,
                        "Clock moved backwards by " + offset + "ms, refusing to generate ID"
                );
            }
        }

        if (timestamp == lastTimestamp) {
            sequence = (sequence + 1L) & SEQUENCE_MASK;
            if (sequence == 0L) {
                timestamp = waitForNextMillis(lastTimestamp);
            }
        } else {
            sequence = 0L;
        }

        lastTimestamp = timestamp;
        return ((timestamp - epoch) << TIMESTAMP_LEFT_SHIFT)
                | (datacenterId << DATACENTER_ID_SHIFT)
                | (workerId << WORKER_ID_SHIFT)
                | sequence;
    }

    public String nextIdStr() {
        return Long.toString(nextId());
    }

    public long parseTimestamp(long id) {
        return (id >>> TIMESTAMP_LEFT_SHIFT) + epoch;
    }

    public long parseDatacenterId(long id) {
        return (id >>> DATACENTER_ID_SHIFT) & MAX_DATACENTER_ID;
    }

    public long parseWorkerId(long id) {
        return (id >>> WORKER_ID_SHIFT) & MAX_WORKER_ID;
    }

    public long getDatacenterId() {
        return datacenterId;
    }

    public long getWorkerId() {
        return workerId;
    }

    protected long currentTimeMillis() {
        return System.currentTimeMillis();
    }

    private long waitForNextMillis(long referenceTimestamp) {
        long timestamp = currentTimeMillis();
        while (timestamp <= referenceTimestamp) {
            Thread.onSpinWait();
            timestamp = currentTimeMillis();
        }
        return timestamp;
    }
}
