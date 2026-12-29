package com.spotwave.sharding;

import com.spotwave.sharding.util.ShardingRouteCalculator;
import org.apache.shardingsphere.infra.util.yaml.representer.ShardingSphereYamlRepresenter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ByteArrayResource;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.representer.Representer;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShardingCompatibilityTest {

    @Test
    void representerPatchShouldSupportBothNoArgAndDumperOptionsConstructors() {
        Representer legacyRepresenter = new Representer();
        Representer springBoot3Representer = new Representer(new DumperOptions());
        ShardingSphereYamlRepresenter shardingRepresenter = new ShardingSphereYamlRepresenter();

        assertNotNull(legacyRepresenter);
        assertNotNull(springBoot3Representer);
        assertNotNull(shardingRepresenter);

        Yaml yaml = new Yaml(shardingRepresenter);
        String dumped = yaml.dump(Map.of("databaseName", "wave_0", "shards", 2));
        assertTrue(dumped.contains("wave_0"));
    }

    @Test
    void springYamlPropertiesFactoryShouldParseNormallyWithPatchedSnakeYaml() {
        String content = "spotwave:\n  sharding:\n    databases: 2\n    tables: 23\n";
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)));
        Properties properties = factory.getObject();

        assertNotNull(properties);
        assertEquals("2", properties.getProperty("spotwave.sharding.databases"));
        assertEquals("23", properties.getProperty("spotwave.sharding.tables"));
    }

    @Test
    void routeCalculatorShouldMatchShardingRules() {
        // user_id=10 -> 10%2=0 (wave_0), (10/2)%2=1 (tb_user_1)
        assertEquals("wave_0", ShardingRouteCalculator.resolveUserDbShard(10L));
        assertEquals("tb_user_1", ShardingRouteCalculator.resolveUserTableShard(10L));

        // user_id=11 -> 11%2=1 (wave_1), voucher_id=20 -> 20%2=0 (tb_voucher_order_0)
        assertEquals("wave_1", ShardingRouteCalculator.resolveOrderDbShard(11L));
        assertEquals("tb_voucher_order_0", ShardingRouteCalculator.resolveOrderTableShard(20L));

        // HASH_MOD on Long order_id=10L must match Long.hashCode(10)=10 -> wave_0 (not "10".hashCode()=1567 -> wave_1)
        assertEquals("wave_0", ShardingRouteCalculator.resolveRouterDbShard(10L));
        assertEquals("tb_voucher_order_router_0", ShardingRouteCalculator.resolveRouterTableShard(10L));
    }
}
