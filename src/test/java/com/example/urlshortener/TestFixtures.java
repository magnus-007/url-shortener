package com.example.urlshortener;

import java.time.Duration;

import com.example.urlshortener.config.AppProperties;

public final class TestFixtures {

    private TestFixtures() {
    }

    public static AppProperties properties() {
        return new AppProperties("http://localhost:8080", 7, Duration.ofHours(24), new AppProperties.Clicks(1000, 100));
    }
}
