package com.example.urlshortener;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End to end against real Postgres and Redis in containers. Skipped (not failed) when Docker
 * is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "app.clicks.flush-interval-ms=100")
@AutoConfigureMockMvc
class UrlShortenerIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redisTemplate;

    private String create(String body) throws Exception {
        String json = mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.code");
    }

    @Test
    void shortenRedirectAndCache() throws Exception {
        String code = create("{\"url\":\"https://example.com/a/very/long/path?x=1\"}");
        assertThat(code).matches("[0-9A-Za-z]{7}");
        assertThat(redisTemplate.hasKey("url:" + code)).isFalse();

        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/a/very/long/path?x=1"));

        assertThat(redisTemplate.hasKey("url:" + code)).isTrue();
        assertThat(redisTemplate.getExpire("url:" + code)).isPositive();

        mvc.perform(get("/api/urls/" + code)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void customAliasAndConflict() throws Exception {
        assertThat(create("{\"url\":\"https://example.com\",\"customAlias\":\"my-link\"}")).isEqualTo("my-link");

        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://other.com\",\"customAlias\":\"my-link\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ALIAS_TAKEN"));

        mvc.perform(get("/my-link")).andExpect(status().isFound()).andExpect(header().string("Location", "https://example.com"));
    }

    @Test
    void invalidUrlAndUnknownCode() throws Exception {
        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"not-a-url\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_URL"));

        mvc.perform(get("/doesNotExist")).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("LINK_NOT_FOUND"));
        mvc.perform(get("/api/urls/doesNotExist/stats")).andExpect(status().isNotFound());
    }

    @Test
    void expiredLinkIsGoneEvenAfterBeingCached() throws Exception {
        String exp = OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(2).toString();
        String code = create("{\"url\":\"https://example.com\",\"expiresAt\":\"" + exp + "\"}");

        mvc.perform(get("/" + code)).andExpect(status().isFound());   // cached now, TTL capped at expiry
        assertThat(redisTemplate.getExpire("url:" + code)).isLessThanOrEqualTo(2);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                mvc.perform(get("/" + code))
                        .andExpect(status().isGone())
                        .andExpect(jsonPath("$.errorCode").value("LINK_EXPIRED")));
    }

    @Test
    void deleteDeactivatesAndEvictsCache() throws Exception {
        String code = create("{\"url\":\"https://example.com\"}");
        mvc.perform(get("/" + code)).andExpect(status().isFound());
        assertThat(redisTemplate.hasKey("url:" + code)).isTrue();

        mvc.perform(delete("/api/urls/" + code)).andExpect(status().isNoContent());

        assertThat(redisTemplate.hasKey("url:" + code)).isFalse();
        mvc.perform(get("/" + code)).andExpect(status().isGone()).andExpect(jsonPath("$.errorCode").value("LINK_DEACTIVATED"));
        mvc.perform(delete("/api/urls/" + code)).andExpect(status().isNoContent());   // idempotent
        mvc.perform(delete("/api/urls/neverExisted")).andExpect(status().isNotFound());
    }

    @Test
    void statsCountClicksAsynchronously() throws Exception {
        String code = create("{\"url\":\"https://example.com\"}");
        String iphone = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Mobile/15E148";
        String desktop = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0";

        mvc.perform(get("/" + code).header("User-Agent", iphone).header("Referer", "https://www.google.com/search?q=x"));
        mvc.perform(get("/" + code).header("User-Agent", iphone).header("Referer", "https://google.com/"));
        mvc.perform(get("/" + code).header("User-Agent", desktop));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                mvc.perform(get("/api/urls/" + code + "/stats").param("days", "7"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalClicks").value(3)));

        mvc.perform(get("/api/urls/" + code + "/stats").param("days", "7"))
                .andExpect(jsonPath("$.days").value(7))
                .andExpect(jsonPath("$.clicksPerDay.length()").value(7))
                .andExpect(jsonPath("$.clicksPerDay[6].clicks").value(3))
                .andExpect(jsonPath("$.topReferrers[0].name").value("google.com"))
                .andExpect(jsonPath("$.topReferrers[0].clicks").value(2))
                .andExpect(jsonPath("$.topReferrers[*].name", hasItem("(direct)")))
                .andExpect(jsonPath("$.devices[0].name").value("MOBILE"))
                .andExpect(jsonPath("$.devices[0].clicks").value(2));
    }

    @Test
    void onlyTheOwnerCanManageALink() throws Exception {
        String json = mvc.perform(post("/api/urls").header("X-User-Id", "alice")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://example.com\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String code = JsonPath.read(json, "$.code");

        mvc.perform(get("/" + code)).andExpect(status().isFound());   // redirects stay public
        mvc.perform(get("/api/urls/" + code).header("X-User-Id", "bob")).andExpect(status().isForbidden());
        mvc.perform(get("/api/urls/" + code + "/stats").header("X-User-Id", "bob"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("NOT_OWNER"));
        mvc.perform(delete("/api/urls/" + code)).andExpect(status().isForbidden());   // no header at all
        mvc.perform(delete("/api/urls/" + code).header("X-User-Id", "alice")).andExpect(status().isNoContent());
    }

    @Test
    void openApiDocsAreServed() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.paths['/api/urls']").exists());
    }
}
