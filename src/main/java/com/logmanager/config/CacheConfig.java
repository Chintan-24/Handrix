package com.logmanager.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * Configures Caffeine as the in-memory cache implementation.
 *
 * WHY CAFFEINE: We have 100 clients × N apps. Reading inventory.yml on every
 * request would be wasteful. Caffeine keeps the parsed result in memory and
 * automatically expires it after 5 minutes so changes to inventory.yml take
 * effect without a restart (or you can force-reload via the admin endpoint).
 *
 * NO REDIS: Single-instance deployment — Caffeine in-process is faster, simpler,
 * and has zero infrastructure overhead.
 */
@Configuration
public class CacheConfig {

    /** Cache name constant — used in @Cacheable annotations throughout the app */
    public static final String INVENTORY_CACHE = "inventory";

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(INVENTORY_CACHE);
        manager.setCaffeine(
            Caffeine.newBuilder()
                // Expire entries 5 minutes after they were written/refreshed.
                // After expiry the next request triggers a fresh load from disk.
                .expireAfterWrite(5, TimeUnit.MINUTES)
                // Upper bound — won't matter in practice (100 clients × ~10 apps = 1000 entries max)
                .maximumSize(5000)
        );
        return manager;
    }
}
