package com.example.urlshortener.click;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceTypeTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36|DESKTOP",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605.1.15 Safari/605.1.15|DESKTOP",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Mobile/15E148|MOBILE",
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) Chrome/131.0 Mobile Safari/537.36|MOBILE",
            "Mozilla/5.0 (iPad; CPU OS 18_0 like Mac OS X)|TABLET",
            "Mozilla/5.0 (Linux; Android 14; SM-X710) Chrome/131.0 Safari/537.36|TABLET",
            "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)|BOT",
            "curl/8.7.1|BOT",
            "SomethingElse/1.0|UNKNOWN",
            "''|UNKNOWN"})
    void classifies(String userAgent, DeviceType expected) {
        assertThat(DeviceType.fromUserAgent(userAgent)).isEqualTo(expected);
    }
}
