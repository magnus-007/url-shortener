package com.example.urlshortener.url;

import java.time.Duration;

import com.example.urlshortener.TestFixtures;
import com.example.urlshortener.config.AppProperties;
import com.example.urlshortener.error.ApiException;
import com.example.urlshortener.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlValidatorTest {

    private final UrlValidator validator = new UrlValidator(TestFixtures.properties());

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com",
            "http://example.com/path?q=1&r=2#frag",
            "https://sub.domain.co.uk:8443/a/b",
            "http://localhost:3000/x",
            "http://192.168.0.1/admin",
            "  https://example.com/trimmed  "})
    void acceptsValidUrls(String url) {
        assertThat(validator.validateUrl(url)).isEqualTo(url.trim());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "   ", "not a url", "example.com", "ftp://example.com/file", "javascript:alert(1)",
            "mailto:me@example.com", "https://", "http://exa mple.com", "https://nodot", "http:///path"})
    void rejectsInvalidUrls(String url) {
        assertThatThrownBy(() -> validator.validateUrl(url))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_URL));
    }

    @Test
    void rejectsTooLongUrl() {
        String url = "https://example.com/" + "a".repeat(2100);
        assertThatThrownBy(() -> validator.validateUrl(url)).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsLinksToItself() {
        UrlValidator v = new UrlValidator(new AppProperties("https://sho.rt", 7, Duration.ofHours(1), new AppProperties.Clicks(10, 10)));
        assertThatThrownBy(() -> v.validateUrl("https://sho.rt/abc")).isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"my-link", "abc", "Promo_2026", "abcdefghijklmnopqrstuvwxyz012345"})
    void acceptsValidAliases(String alias) {
        validator.validateAlias(alias);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "has space", "dots.here", "slash/x", "api", "API", "swagger-ui", "actuator"})
    void rejectsInvalidOrReservedAliases(String alias) {
        assertThatThrownBy(() -> validator.validateAlias(alias))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_ALIAS));
    }
}
