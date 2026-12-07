package com.example.urlshortener.url;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;

import com.example.urlshortener.click.ClickEvent;
import com.example.urlshortener.click.ClickRecorder;
import com.example.urlshortener.url.UrlCache.CachedUrl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Redirect")
public class RedirectController {

    private final ShortUrlService service;
    private final ClickRecorder clicks;
    private final Clock clock;

    public RedirectController(ShortUrlService service, ClickRecorder clicks, Clock clock) {
        this.service = service;
        this.clicks = clicks;
        this.clock = clock;
    }

    /**
     * The hot path: one Redis lookup (Postgres on a miss), one in-memory queue offer, 302.
     * The regex keeps this from matching paths with dots, such as /favicon.ico or /swagger-ui.html.
     */
    @GetMapping("/{code:[A-Za-z0-9_-]{1,32}}")
    @Operation(summary = "Redirect to the original URL", responses = {
            @ApiResponse(responseCode = "302", description = "Redirect; the target is in the Location header"),
            @ApiResponse(responseCode = "404", description = "Unknown code",
                    content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "410", description = "Link expired or deactivated",
                    content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> redirect(
            @PathVariable String code,
            @RequestHeader(value = HttpHeaders.REFERER, required = false) String referer,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        CachedUrl url = service.resolve(code);
        clicks.record(new ClickEvent(url.id(), Instant.now(clock), truncate(referer), truncate(userAgent)));
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(url.longUrl()))
                .cacheControl(CacheControl.noStore())   // browsers must come back each time, so every click is counted
                .build();
    }

    private static String truncate(String header) {
        return header != null && header.length() > 1024 ? header.substring(0, 1024) : header;
    }
}
