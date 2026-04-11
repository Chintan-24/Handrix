package com.logmanager;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Application entry point.
 *
 * @EnableCaching  — activates Spring's @Cacheable / @CacheEvict support (Caffeine)
 * @EnableScheduling — activates @Scheduled methods (used for SSH session eviction)
 */
@SpringBootApplication
@EnableCaching
@EnableScheduling
public class LogManagerApplication {

    public static void main(String[] args) {
        SpringApplication.run(LogManagerApplication.class, args);
    }
}
