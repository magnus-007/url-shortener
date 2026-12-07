package com.example.urlshortener.url;

import java.time.Clock;
import java.time.Instant;

import com.example.urlshortener.config.AppProperties;
import com.example.urlshortener.error.ApiException;
import com.example.urlshortener.url.UrlCache.CachedUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShortUrlService {

    private static final Logger log = LoggerFactory.getLogger(ShortUrlService.class);
    static final int MAX_GENERATION_ATTEMPTS = 5;

    private final ShortUrlRepository repository;
    private final CodeGenerator codeGenerator;
    private final UrlValidator validator;
    private final UrlCache cache;
    private final Clock clock;
    private final String baseUrl;

    public ShortUrlService(ShortUrlRepository repository, CodeGenerator codeGenerator, UrlValidator validator,
                           UrlCache cache, Clock clock, AppProperties properties) {
        this.repository = repository;
        this.codeGenerator = codeGenerator;
        this.validator = validator;
        this.cache = cache;
        this.clock = clock;
        this.baseUrl = properties.normalizedBaseUrl();
    }

    /**
     * Creates a link. A custom alias is used as-is (409 if taken); otherwise a random code is
     * generated, retrying on the rare collision. The database unique constraint settles races
     * between concurrent requests for the same code.
     */
    public UrlResponse create(CreateUrlRequest request) {
        String longUrl = validator.validateUrl(request.url());
        Instant now = Instant.now(clock);
        Instant expiresAt = request.expiresAt() == null ? null : request.expiresAt().toInstant();

        String alias = request.customAlias();
        if (alias != null && !alias.isBlank()) {
            validator.validateAlias(alias);
            if (repository.existsByCode(alias)) {
                throw ApiException.aliasTaken(alias);
            }
            try {
                return toResponse(repository.saveAndFlush(new ShortUrl(alias, longUrl, true, now, expiresAt)));
            } catch (DataIntegrityViolationException e) {
                throw ApiException.aliasTaken(alias); // lost a race with another request
            }
        }

        for (int attempt = 1; attempt <= MAX_GENERATION_ATTEMPTS; attempt++) {
            String code = codeGenerator.next();
            if (repository.existsByCode(code)) {
                log.info("Generated code collision on attempt {}", attempt);
                continue;
            }
            try {
                return toResponse(repository.saveAndFlush(new ShortUrl(code, longUrl, false, now, expiresAt)));
            } catch (DataIntegrityViolationException e) {
                log.info("Generated code collision on insert, attempt {}", attempt);
            }
        }
        throw new IllegalStateException("Could not generate a unique code after " + MAX_GENERATION_ATTEMPTS + " attempts");
    }

    /**
     * Resolves a code for redirecting: Redis first, Postgres on a miss (then cached).
     *
     * @throws ApiException 404 if unknown, 410 if expired or deactivated
     */
    public CachedUrl resolve(String code) {
        Instant now = Instant.now(clock);
        CachedUrl cached = cache.get(code).orElse(null);
        if (cached != null) {
            if (cached.expiresAt() != null && !now.isBefore(cached.expiresAt())) {
                cache.evict(code);
                throw ApiException.expired(code);
            }
            return cached;
        }

        ShortUrl url = repository.findByCode(code).orElseThrow(() -> ApiException.notFound(code));
        if (!url.isActive()) {
            throw ApiException.deactivated(code);
        }
        if (url.isExpiredAt(now)) {
            throw ApiException.expired(code);
        }
        CachedUrl resolved = new CachedUrl(url.getId(), url.getLongUrl(), url.getExpiresAt());
        cache.put(code, resolved);
        return resolved;
    }

    @Transactional(readOnly = true)
    public UrlResponse get(String code) {
        return toResponse(findOrThrow(code));
    }

    /** Looks up a link whether or not it is active or expired (used by stats). */
    @Transactional(readOnly = true)
    public ShortUrl findOrThrow(String code) {
        return repository.findByCode(code).orElseThrow(() -> ApiException.notFound(code));
    }

    /**
     * Soft-deletes a link: it stops redirecting (410) but keeps its stats, and the code is not
     * handed out again. Deleting an already deactivated link is a no-op. Not transactional on
     * purpose: the cache is evicted only after the database change has committed.
     */
    public void deactivate(String code) {
        ShortUrl url = findOrThrow(code);
        if (url.isActive()) {
            url.deactivate(Instant.now(clock));
            repository.save(url);   // commits here, so the eviction below cannot be undone by a stale re-cache
        }
        cache.evict(code);
    }

    private UrlResponse toResponse(ShortUrl url) {
        return UrlResponse.from(url, baseUrl);
    }
}
