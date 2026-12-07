package com.example.urlshortener.click;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReferrersTest {

    @Test
    void reducesToHostWithoutWww() {
        assertThat(Referrers.hostOf("https://www.Google.com/search?q=x")).isEqualTo("google.com");
        assertThat(Referrers.hostOf("https://news.ycombinator.com/item?id=1")).isEqualTo("news.ycombinator.com");
    }

    @Test
    void missingOrBrokenIsDirect() {
        assertThat(Referrers.hostOf(null)).isNull();
        assertThat(Referrers.hostOf("")).isNull();
        assertThat(Referrers.hostOf("not a url")).isNull();
        assertThat(Referrers.hostOf("android-app://")).isNull();
    }
}
