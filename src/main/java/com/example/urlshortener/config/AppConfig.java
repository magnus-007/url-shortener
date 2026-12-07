package com.example.urlshortener.config;

import java.time.Clock;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AppConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                .title("URL Shortener API")
                .version("1.0.0")
                .description("""
                        Shorten URLs, redirect, and read click statistics.

                        Errors are returned as RFC 9457 problem details (`application/problem+json`) \
                        with an extra `errorCode` field. The redirect endpoint `GET /{code}` is listed too, \
                        but Swagger UI cannot follow a cross-origin 302, so try it in a browser or with curl."""));
    }
}
