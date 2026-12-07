package com.example.urlshortener.url;

import java.time.OffsetDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateUrlRequest(
        @Schema(description = "The long URL to shorten (http or https)", example = "https://example.com/some/very/long/path?x=1")
        @NotBlank(message = "url is required")
        @Size(max = UrlValidator.MAX_URL_LENGTH, message = "url must be at most 2048 characters")
        String url,

        @Schema(description = "Optional custom code: 3-32 letters, digits, '-' or '_'", example = "my-link", nullable = true)
        @Pattern(regexp = UrlValidator.ALIAS_REGEX, message = "customAlias must be 3-32 characters: letters, digits, '-' or '_'")
        String customAlias,

        @Schema(description = "Optional expiry time (ISO-8601, must be in the future)", example = "2027-01-31T23:59:59Z", nullable = true)
        @Future(message = "expiresAt must be in the future")
        OffsetDateTime expiresAt) {
}
