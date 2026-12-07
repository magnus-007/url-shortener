package com.example.urlshortener.url;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import com.example.urlshortener.click.ClickRecorder;
import com.example.urlshortener.click.StatsService;
import com.example.urlshortener.error.ApiException;
import com.example.urlshortener.url.UrlCache.CachedUrl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP layer only (services mocked): status codes and the shared error format. Runs without Docker. */
@WebMvcTest({UrlController.class, RedirectController.class})
@Import(WebLayerTest.Config.class)
class WebLayerTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired MockMvc mvc;
    @MockitoBean ShortUrlService service;
    @MockitoBean StatsService stats;
    @MockitoBean ClickRecorder clicks;

    @Test
    void createReturns201WithLocation() throws Exception {
        when(service.create(any(), any())).thenReturn(new UrlResponse("abc12X7", "http://localhost:8080/abc12X7",
                "https://example.com", false, true, Instant.parse("2026-12-07T12:00:00Z"), null));

        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://example.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost:8080/abc12X7"))
                .andExpect(jsonPath("$.code").value("abc12X7"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-07T12:00:00Z"))
                .andExpect(jsonPath("$.expiresAt").doesNotExist());
    }

    @Test
    void missingUrlIsValidationError() throws Exception {
        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("url"))
                .andExpect(jsonPath("$.instance").value("/api/urls"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void pastExpiryAndBadAliasAreValidationErrors() throws Exception {
        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com\",\"customAlias\":\"a b\",\"expiresAt\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void malformedJsonIsMalformedRequest() throws Exception {
        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MALFORMED_REQUEST"));
    }

    @Test
    void serviceErrorsUseTheSameFormat() throws Exception {
        when(service.create(any(), any())).thenThrow(ApiException.aliasTaken("my-link"));

        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com\",\"customAlias\":\"my-link\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ALIAS_TAKEN"))
                .andExpect(jsonPath("$.detail").value("Alias 'my-link' is already taken"));
    }

    @Test
    void wrongMethodAndMediaTypeUseTheSameFormat() throws Exception {
        mvc.perform(post("/api/urls").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/urls/abc"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void redirectReturns302AndRecordsClick() throws Exception {
        when(service.resolve("abc")).thenReturn(new CachedUrl(1, "https://example.com/target", null));

        mvc.perform(get("/abc").header("User-Agent", "curl/8").header("Referer", "https://google.com/"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/target"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(clicks).record(any());
    }

    @Test
    void redirectUnknownIs404AndExpiredIs410() throws Exception {
        when(service.resolve("nope")).thenThrow(ApiException.notFound("nope"));
        when(service.resolve("old")).thenThrow(ApiException.expired("old"));

        mvc.perform(get("/nope")).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("LINK_NOT_FOUND"));
        mvc.perform(get("/old")).andExpect(status().isGone()).andExpect(jsonPath("$.errorCode").value("LINK_EXPIRED"));
        verifyNoInteractions(clicks);
    }

    @Test
    void statsDaysOutOfRangeIsValidationError() throws Exception {
        mvc.perform(get("/api/urls/abc/stats").param("days", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void userHeaderIsPassedToTheService() throws Exception {
        when(service.create(any(), any())).thenReturn(new UrlResponse("abc12X7", "http://localhost:8080/abc12X7",
                "https://example.com", false, true, Instant.parse("2026-12-07T12:00:00Z"), null));

        mvc.perform(post("/api/urls").header("X-User-Id", "user-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://example.com\"}"))
                .andExpect(status().isCreated());
        verify(service).create(any(), eq("user-1"));

        mvc.perform(delete("/api/urls/abc").header("X-User-Id", "user-1")).andExpect(status().isNoContent());
        verify(service).deactivate("abc", "user-1");
    }

    @Test
    void notOwnerIs403() throws Exception {
        doThrow(ApiException.notOwner("abc")).when(service).deactivate("abc", "user-2");

        mvc.perform(delete("/api/urls/abc").header("X-User-Id", "user-2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("NOT_OWNER"));
    }

    @Test
    void deleteReturns204AndUnknownIs404() throws Exception {
        mvc.perform(delete("/api/urls/abc")).andExpect(status().isNoContent());
        doThrow(ApiException.notFound("zzz")).when(service).deactivate(eq("zzz"), any());
        mvc.perform(delete("/api/urls/zzz")).andExpect(status().isNotFound());
    }
}
