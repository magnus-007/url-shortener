package com.example.urlshortener.url;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.example.urlshortener.config.AppProperties;
import com.example.urlshortener.error.ApiException;
import com.example.urlshortener.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Checks long URLs and custom aliases. Throws a 400 {@link ApiException} when either is invalid. */
@Component
public class UrlValidator {

    public static final int MAX_URL_LENGTH = 2048;
    public static final String ALIAS_REGEX = "^[A-Za-z0-9_-]{3,32}$";

    private static final Pattern ALIAS = Pattern.compile(ALIAS_REGEX);

    /** Paths the application itself serves; an alias with one of these names could never be reached. */
    private static final Set<String> RESERVED_ALIASES = Set.of(
            "api", "actuator", "swagger-ui", "swagger-ui.html", "v3", "error", "health", "favicon.ico");

    private final String ownHost;

    public UrlValidator(AppProperties properties) {
        this.ownHost = hostOf(properties.normalizedBaseUrl());
    }

    /** Returns the URL trimmed, or throws if it is not an absolute http(s) URL with a host. */
    public String validateUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalidUrl("URL must not be empty");
        }
        String url = raw.trim();
        if (url.length() > MAX_URL_LENGTH) {
            throw invalidUrl("URL must be at most " + MAX_URL_LENGTH + " characters");
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw invalidUrl("URL is malformed: " + e.getReason());
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw invalidUrl("URL must start with http:// or https://");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw invalidUrl("URL must contain a valid host");
        }
        if (!host.contains(".") && !host.equalsIgnoreCase("localhost") && !host.startsWith("[")) {
            throw invalidUrl("URL host must be a domain name or IP address");
        }
        if (ownHost != null && host.equalsIgnoreCase(ownHost) && !host.equalsIgnoreCase("localhost")) {
            throw invalidUrl("URL must not point to this shortener");
        }
        return url;
    }

    public void validateAlias(String alias) {
        if (!ALIAS.matcher(alias).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_ALIAS,
                    "Alias must be 3-32 characters: letters, digits, '-' or '_'");
        }
        if (RESERVED_ALIASES.contains(alias.toLowerCase(Locale.ROOT))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_ALIAS,
                    "Alias '" + alias + "' is reserved");
        }
    }

    private static ApiException invalidUrl(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_URL, message);
    }

    private static String hostOf(String url) {
        try {
            return new URI(url).getHost();
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
