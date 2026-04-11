package com.logmanager.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC tweaks needed for SSE (log tail) and large file streaming.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * WHY: Spring's default async timeout is 30 seconds. SSE log tail streams
     * stay open for minutes or hours. Setting -1 removes the global limit.
     * Individual SseEmitter instances can still have their own timeout.
     */
    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setDefaultTimeout(-1);
    }
}
