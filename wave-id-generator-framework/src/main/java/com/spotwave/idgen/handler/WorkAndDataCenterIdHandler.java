package com.spotwave.idgen.handler;

import com.spotwave.idgen.config.IdGeneratorProperties;
import com.spotwave.idgen.model.WorkDataCenterId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.util.Collections;
import java.util.List;

/**
 * Allocates unique (datacenterId, workerId) coordinates using Redis Lua coordination
 * with deterministic local fallback when Redis is unavailable.
 */
@Slf4j
public class WorkAndDataCenterIdHandler {

    public static final long MAX_WORKER_ID = 31L;
    public static final long MAX_DATACENTER_ID = 31L;

    private final StringRedisTemplate stringRedisTemplate;
    private final IdGeneratorProperties properties;
    private final DefaultRedisScript<List> allocationScript;

    public WorkAndDataCenterIdHandler(StringRedisTemplate stringRedisTemplate, IdGeneratorProperties properties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.properties = properties;
        this.allocationScript = new DefaultRedisScript<>();
        this.allocationScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/workAndDataCenterId.lua")));
        this.allocationScript.setResultType(List.class);
    }

    public WorkDataCenterId allocate() {
        if (properties.getManualDatacenterId() >= 0 && properties.getManualWorkerId() >= 0) {
            long dc = Math.floorMod(properties.getManualDatacenterId(), MAX_DATACENTER_ID + 1);
            long wk = Math.floorMod(properties.getManualWorkerId(), MAX_WORKER_ID + 1);
            log.info("Allocated manual Snowflake node coordinates: datacenterId={}, workerId={}", dc, wk);
            return new WorkDataCenterId(dc, wk);
        }

        if (properties.isRedisAllocationEnabled() && stringRedisTemplate != null) {
            try {
                @SuppressWarnings("unchecked")
                List<Object> result = stringRedisTemplate.execute(
                        allocationScript,
                        Collections.singletonList(properties.getRedisSlotKey()),
                        String.valueOf(MAX_WORKER_ID),
                        String.valueOf(MAX_DATACENTER_ID)
                );
                if (result != null && result.size() >= 2) {
                    long dc = Long.parseLong(String.valueOf(result.get(0)));
                    long wk = Long.parseLong(String.valueOf(result.get(1)));
                    log.info("Allocated Snowflake coordinates via Redis Lua: datacenterId={}, workerId={}", dc, wk);
                    return new WorkDataCenterId(dc, wk);
                }
            } catch (Exception ex) {
                log.warn("Redis Lua Snowflake slot allocation unavailable, falling back to local node hash: {}", ex.getMessage());
            }
        }

        return allocateLocally();
    }

    public WorkDataCenterId allocateLocally() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostAddress();
        } catch (Exception ex) {
            host = "127.0.0.1";
        }
        String runtimeName = ManagementFactory.getRuntimeMXBean().getName();
        long dc = Math.floorMod(host.hashCode(), MAX_DATACENTER_ID + 1);
        long wk = Math.floorMod((host + "#" + runtimeName).hashCode(), MAX_WORKER_ID + 1);
        log.info("Allocated fallback local Snowflake coordinates: datacenterId={}, workerId={}", dc, wk);
        return new WorkDataCenterId(dc, wk);
    }
}
