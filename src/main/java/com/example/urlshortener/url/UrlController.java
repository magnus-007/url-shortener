package com.example.urlshortener.url;

import java.net.URI;

import com.example.urlshortener.click.StatsResponse;
import com.example.urlshortener.click.StatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/urls")
@Tag(name = "Links", description = "Create, inspect and delete short links")
public class UrlController {

    private final ShortUrlService service;
    private final StatsService stats;

    public UrlController(ShortUrlService service, StatsService stats) {
        this.service = service;
        this.stats = stats;
    }

    @PostMapping
    @Operation(summary = "Shorten a URL", responses = {
            @ApiResponse(responseCode = "201", description = "Created"),
            @ApiResponse(responseCode = "400", description = "Invalid URL, alias or expiry",
                    content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Custom alias already taken",
                    content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<UrlResponse> create(@Valid @RequestBody CreateUrlRequest request) {
        UrlResponse created = service.create(request);
        return ResponseEntity.created(URI.create(created.shortUrl())).body(created);
    }

    @GetMapping("/{code}")
    @Operation(summary = "Get a link's details", responses = {
            @ApiResponse(responseCode = "200", description = "Found"),
            @ApiResponse(responseCode = "404", description = "Unknown code",
                    content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
    public UrlResponse get(@PathVariable String code) {
        return service.get(code);
    }

    @GetMapping("/{code}/stats")
    @Operation(summary = "Click statistics",
            description = "Total clicks, clicks per UTC day for the last `days` days, top 10 referrer hosts and clicks by device type. "
                    + "Clicks are written asynchronously, so a click shows up here about a second after the redirect.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Stats"),
                    @ApiResponse(responseCode = "404", description = "Unknown code",
                            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
    public StatsResponse stats(
            @PathVariable String code,
            @Parameter(description = "Days of per-day history, 1-365")
            @RequestParam(defaultValue = "" + StatsService.DEFAULT_DAYS)
            @Min(value = 1, message = "days must be at least 1")
            @Max(value = StatsService.MAX_DAYS, message = "days must be at most 365") int days) {
        return stats.stats(code, days);
    }

    @DeleteMapping("/{code}")
    @Operation(summary = "Deactivate a link",
            description = "The link stops redirecting (410 Gone) but keeps its stats; the code is never reused.",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Deactivated (also returned if it already was)"),
                    @ApiResponse(responseCode = "404", description = "Unknown code",
                            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> delete(@PathVariable String code) {
        service.deactivate(code);
        return ResponseEntity.noContent().build();
    }
}
