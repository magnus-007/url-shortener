package com.example.urlshortener.click;

import java.util.Locale;

public enum DeviceType {
    DESKTOP, MOBILE, TABLET, BOT, UNKNOWN;

    /** A deliberately small User-Agent classifier; good enough for dashboards, not for fingerprinting. */
    public static DeviceType fromUserAgent(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return UNKNOWN;
        }
        String ua = userAgent.toLowerCase(Locale.ROOT);
        if (ua.contains("bot") || ua.contains("crawler") || ua.contains("spider") || ua.contains("slurp")
                || ua.contains("curl") || ua.contains("wget") || ua.contains("python-requests")
                || ua.contains("postman") || ua.contains("headless") || ua.contains("facebookexternalhit")) {
            return BOT;
        }
        if (ua.contains("ipad") || ua.contains("tablet") || ua.contains("kindle") || ua.contains("silk")
                || (ua.contains("android") && !ua.contains("mobile"))) {
            return TABLET;
        }
        if (ua.contains("mobi") || ua.contains("iphone") || ua.contains("ipod") || ua.contains("android")
                || ua.contains("windows phone")) {
            return MOBILE;
        }
        if (ua.contains("windows") || ua.contains("macintosh") || ua.contains("mac os") || ua.contains("x11")
                || ua.contains("linux") || ua.contains("cros")) {
            return DESKTOP;
        }
        return UNKNOWN;
    }
}
