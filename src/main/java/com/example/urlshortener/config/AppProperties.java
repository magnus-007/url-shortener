package com.example.urlshortener.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Application settings, bound from the {@code app.*} properties.
 *
 * @param baseUrl    public base URL used to build short links, e.g. {@code https://sho.rt}
 * @param codeLength length of generated codes (base62 characters)
 * @param cacheTtl   how long a resolved code stays in Redis (capped by the link's expiry)
 * @param clicks     settings for asynchronous click recording
 */
@ConfigurationProperties("app")
public record AppProperties(
        @DefaultValue("http://localhost:8080") String baseUrl,
        @DefaultValue("7") int codeLength,
        @DefaultValue("24h") Duration cacheTtl,
        @DefaultValue Clicks clicks) {

    /**
     * @param queueCapacity max click events buffered in memory; events beyond this are dropped
     * @param batchSize     max rows written per batch insert
     */
    public record Clicks(
            @DefaultValue("100000") int queueCapacity,
            @DefaultValue("500") int batchSize) {
    }

    /** Base URL without a trailing slash. */
    public String normalizedBaseUrl() {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
