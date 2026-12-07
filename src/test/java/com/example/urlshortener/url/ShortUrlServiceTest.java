package com.example.urlshortener.url;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import com.example.urlshortener.TestFixtures;
import com.example.urlshortener.error.ApiException;
import com.example.urlshortener.error.ErrorCode;
import com.example.urlshortener.url.UrlCache.CachedUrl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShortUrlServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    private ShortUrlRepository repository;
    private CodeGenerator generator;
    private UrlCache cache;
    private ShortUrlService service;

    @BeforeEach
    void setUp() {
        repository = mock(ShortUrlRepository.class);
        generator = mock(CodeGenerator.class);
        cache = mock(UrlCache.class);
        service = new ShortUrlService(repository, generator, new UrlValidator(TestFixtures.properties()), cache,
                Clock.fixed(NOW, ZoneOffset.UTC), TestFixtures.properties());
        when(repository.saveAndFlush(any())).thenAnswer(inv -> {
            ShortUrl u = inv.getArgument(0);
            u.setId(1L);
            return u;
        });
    }

    @Test
    void createsWithGeneratedCode() {
        when(generator.next()).thenReturn("abc12X7");

        UrlResponse r = service.create(new CreateUrlRequest("https://example.com/long", null, null), null);

        assertThat(r.code()).isEqualTo("abc12X7");
        assertThat(r.shortUrl()).isEqualTo("http://localhost:8080/abc12X7");
        assertThat(r.customAlias()).isFalse();
        assertThat(r.createdAt()).isEqualTo(NOW);
    }

    @Test
    void retriesWhenGeneratedCodeExists() {
        when(generator.next()).thenReturn("taken01", "free002");
        when(repository.existsByCode("taken01")).thenReturn(true);

        assertThat(service.create(new CreateUrlRequest("https://example.com", null, null), null).code()).isEqualTo("free002");
    }

    @Test
    void retriesWhenInsertHitsUniqueConstraint() {
        when(generator.next()).thenReturn("race001", "free002");
        doThrow(new DataIntegrityViolationException("dup"))
                .doAnswer(inv -> inv.getArgument(0))
                .when(repository).saveAndFlush(any());

        assertThat(service.create(new CreateUrlRequest("https://example.com", null, null), null).code()).isEqualTo("free002");
    }

    @Test
    void givesUpAfterMaxAttempts() {
        when(generator.next()).thenReturn("same000");
        when(repository.existsByCode("same000")).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CreateUrlRequest("https://example.com", null, null), null))
                .isInstanceOf(IllegalStateException.class);
        verify(generator, times(ShortUrlService.MAX_GENERATION_ATTEMPTS)).next();
    }

    @Test
    void createsWithCustomAliasAndExpiry() {
        OffsetDateTime exp = OffsetDateTime.parse("2027-01-01T00:00:00Z");
        UrlResponse r = service.create(new CreateUrlRequest("https://example.com", "my-link", exp), null);

        assertThat(r.code()).isEqualTo("my-link");
        assertThat(r.customAlias()).isTrue();
        assertThat(r.expiresAt()).isEqualTo(exp.toInstant());
        verify(generator, never()).next();
    }

    @Test
    void takenAliasIsConflict() {
        when(repository.existsByCode("my-link")).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CreateUrlRequest("https://example.com", "my-link", null), null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ALIAS_TAKEN);
                });
    }

    @Test
    void aliasRaceOnInsertIsConflict() {
        doThrow(new DataIntegrityViolationException("dup")).when(repository).saveAndFlush(any());

        assertThatThrownBy(() -> service.create(new CreateUrlRequest("https://example.com", "my-link", null), null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void invalidUrlIsRejectedBeforeTouchingTheDatabase() {
        assertThatThrownBy(() -> service.create(new CreateUrlRequest("ftp://example.com", null, null), null))
                .isInstanceOf(ApiException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void resolveUsesCacheWhenPresent() {
        when(cache.get("abc")).thenReturn(Optional.of(new CachedUrl(1, "https://example.com", null)));

        assertThat(service.resolve("abc").longUrl()).isEqualTo("https://example.com");
        verify(repository, never()).findByCode(anyString());
    }

    @Test
    void resolveLoadsFromDatabaseAndCaches() {
        ShortUrl url = new ShortUrl("abc", "https://example.com", false, NOW, null);
        url.setId(5L);
        when(cache.get("abc")).thenReturn(Optional.empty());
        when(repository.findByCode("abc")).thenReturn(Optional.of(url));

        assertThat(service.resolve("abc").id()).isEqualTo(5L);
        verify(cache).put(eq("abc"), any());
    }

    @Test
    void resolveUnknownIsNotFound() {
        when(cache.get("nope")).thenReturn(Optional.empty());
        when(repository.findByCode("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolve("nope"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void resolveExpiredIsGone() {
        ShortUrl url = new ShortUrl("old", "https://example.com", false, NOW.minusSeconds(100), NOW.minusSeconds(1));
        when(cache.get("old")).thenReturn(Optional.empty());
        when(repository.findByCode("old")).thenReturn(Optional.of(url));

        assertThatThrownBy(() -> service.resolve("old"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LINK_EXPIRED));
        verify(cache, never()).put(anyString(), any());
    }

    @Test
    void resolveExpiredFromCacheIsGoneAndEvicted() {
        when(cache.get("old")).thenReturn(Optional.of(new CachedUrl(1, "https://example.com", NOW)));

        assertThatThrownBy(() -> service.resolve("old"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.GONE));
        verify(cache).evict("old");
    }

    @Test
    void resolveDeactivatedIsGone() {
        ShortUrl url = new ShortUrl("del", "https://example.com", false, NOW, null);
        url.deactivate(NOW);
        when(cache.get("del")).thenReturn(Optional.empty());
        when(repository.findByCode("del")).thenReturn(Optional.of(url));

        assertThatThrownBy(() -> service.resolve("del"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LINK_DEACTIVATED));
    }

    @Test
    void createRecordsTheOwner() {
        when(generator.next()).thenReturn("abc12X7");
        service.create(new CreateUrlRequest("https://example.com", null, null), "user-1");
        verify(repository).saveAndFlush(org.mockito.ArgumentMatchers.argThat(u -> "user-1".equals(u.getOwnerId())));
    }

    @Test
    void onlyTheOwnerCanManageAnOwnedLink() {
        ShortUrl owned = new ShortUrl("mine", "https://example.com", false, NOW, null, "user-1");
        when(repository.findByCode("mine")).thenReturn(Optional.of(owned));

        assertThat(service.findManageable("mine", "user-1")).isSameAs(owned);
        for (String caller : new String[] {"user-2", null}) {
            assertThatThrownBy(() -> service.findManageable("mine", caller))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_OWNER);
                    });
        }
        assertThatThrownBy(() -> service.deactivate("mine", "user-2")).isInstanceOf(ApiException.class);
        assertThat(owned.isActive()).isTrue();
    }

    @Test
    void linksWithoutOwnerCanBeManagedByAnyone() {
        ShortUrl legacy = new ShortUrl("old", "https://example.com", false, NOW, null);
        when(repository.findByCode("old")).thenReturn(Optional.of(legacy));

        assertThat(service.findManageable("old", "user-2")).isSameAs(legacy);
        assertThat(service.findManageable("old", null)).isSameAs(legacy);
    }

    @Test
    void deactivateSavesAndEvicts() {
        ShortUrl url = new ShortUrl("abc", "https://example.com", false, NOW, null);
        when(repository.findByCode("abc")).thenReturn(Optional.of(url));

        service.deactivate("abc", null);

        assertThat(url.isActive()).isFalse();
        assertThat(url.getDeletedAt()).isEqualTo(NOW);
        verify(repository).save(url);
        verify(cache).evict("abc");
    }
}
