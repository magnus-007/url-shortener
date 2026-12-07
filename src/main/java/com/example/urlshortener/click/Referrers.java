package com.example.urlshortener.click;

import java.net.URI;
import java.util.Locale;

final class Referrers {

    private Referrers() {
    }

    /**
     * Reduces a Referer header to its host ("www.google.com" becomes "google.com"), so stats
     * group by site rather than by page. Returns null for a missing or unparsable header,
     * which stats report as direct traffic.
     */
    static String hostOf(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            String host = URI.create(referer.trim()).getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) {
                host = host.substring(4);
            }
            return host.length() > 255 ? host.substring(0, 255) : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
