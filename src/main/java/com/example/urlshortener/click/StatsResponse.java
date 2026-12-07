package com.example.urlshortener.click;

import java.time.LocalDate;
import java.util.List;

public record StatsResponse(
        String code,
        long totalClicks,
        int days,
        List<DailyCount> clicksPerDay,
        List<NamedCount> topReferrers,
        List<NamedCount> devices) {

    public record DailyCount(LocalDate date, long clicks) {
    }

    public record NamedCount(String name, long clicks) {
    }
}
