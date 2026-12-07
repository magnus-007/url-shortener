package com.example.urlshortener.click;

import java.time.Instant;

/** A raw click, captured on the request thread. Parsing happens later, off the redirect path. */
public record ClickEvent(long shortUrlId, Instant clickedAt, String referer, String userAgent) {
}
