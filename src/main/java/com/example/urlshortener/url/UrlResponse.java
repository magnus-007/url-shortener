package com.example.urlshortener.url;

import java.time.Instant;

public record UrlResponse(
        String code,
        String shortUrl,
        String longUrl,
        boolean customAlias,
        boolean active,
        Instant createdAt,
        Instant expiresAt) {

    static UrlResponse from(ShortUrl url, String baseUrl) {
        return new UrlResponse(url.getCode(), baseUrl + "/" + url.getCode(), url.getLongUrl(),
                url.isCustomAlias(), url.isActive(), url.getCreatedAt(), url.getExpiresAt());
    }
}
