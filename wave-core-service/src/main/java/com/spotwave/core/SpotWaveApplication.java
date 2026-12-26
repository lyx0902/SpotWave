package com.spotwave.core;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SpotWave core service entrypoint.
 */
@EnableAsync
@EnableScheduling
@MapperScan("com.spotwave.core.mapper")
@SpringBootApplication(scanBasePackages = {"com.spotwave.core", "com.spotwave.common"})
public class SpotWaveApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpotWaveApplication.class, args);
    }
}
