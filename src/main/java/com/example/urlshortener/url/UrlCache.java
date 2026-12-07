package com.example.urlshortener.url;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import com.example.urlshortener.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Cache-aside store for resolved codes, as Redis hashes under {@code url:{code}}.
 *
 * <p>Only active links are cached. The TTL is the configured cache TTL, but never past the
 * link's expiry, so a cached entry cannot outlive the link. Codes that are read often keep
 * being re-cached while rarely used ones drop out; Redis runs with an LRU eviction policy
 * (see docker-compose.yml), so under memory pressure the popular codes are the ones that stay.
 *
 * <p>Redis errors are logged and treated as a cache miss: if Redis is down, redirects still
 * work from Postgres, only slower.
 */
@Component
public class UrlCache {

    private static final Logger log = LoggerFactory.getLogger(UrlCache.class);
    static final String PREFIX = "url:";

    private final StringRedisTemplate redis;
    private final Duration ttl;
    private final Clock clock;

    public UrlCache(StringRedisTemplate redis, AppProperties properties, Clock clock) {
        this.redis = redis;
        this.ttl = properties.cacheTtl();
        this.clock = clock;
    }

    /** What the redirect path needs to know about a link. */
    public record CachedUrl(long id, String longUrl, Instant expiresAt) {
    }

    public Optional<CachedUrl> get(String code) {
        try {
            Map<Object, Object> entries = redis.opsForHash().entries(PREFIX + code);
            if (entries.isEmpty()) {
                return Optional.empty();
            }
            String exp = (String) entries.get("exp");
            return Optional.of(new CachedUrl(
                    Long.parseLong((String) entries.get("id")),
                    (String) entries.get("url"),
                    exp == null || exp.isEmpty() ? null : Instant.ofEpochMilli(Long.parseLong(exp))));
        } catch (RuntimeException e) {
            log.warn("Redis read failed for {}; falling back to the database: {}", code, e.getMessage());
            return Optional.empty();
        }
    }

    public void put(String code, CachedUrl value) {
        Duration effectiveTtl = ttl;
        if (value.expiresAt() != null) {
            Duration untilExpiry = Duration.between(Instant.now(clock), value.expiresAt());
            if (untilExpiry.isNegative() || untilExpiry.isZero()) {
                return;
            }
            if (untilExpiry.compareTo(effectiveTtl) < 0) {
                effectiveTtl = untilExpiry;
            }
        }
        Map<String, String> fields = new HashMap<>();
        fields.put("id", Long.toString(value.id()));
        fields.put("url", value.longUrl());
        fields.put("exp", value.expiresAt() == null ? "" : Long.toString(value.expiresAt().toEpochMilli()));
        try {
            String key = PREFIX + code;
            redis.opsForHash().putAll(key, fields);
            redis.expire(key, effectiveTtl.toMillis(), TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            log.warn("Redis write failed for {}: {}", code, e.getMessage());
        }
    }

    public void evict(String code) {
        try {
            redis.delete(PREFIX + code);
        } catch (RuntimeException e) {
            log.warn("Redis evict failed for {}: {}", code, e.getMessage());
        }
    }
}
