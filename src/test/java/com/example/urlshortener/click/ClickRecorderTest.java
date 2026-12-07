package com.example.urlshortener.click;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.example.urlshortener.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ClickRecorderTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    private ClickRecorder recorder(int capacity, int batchSize) {
        return new ClickRecorder(jdbc, new AppProperties("http://x", 7, Duration.ofHours(1),
                new AppProperties.Clicks(capacity, batchSize)));
    }

    private static ClickEvent click() {
        return new ClickEvent(1L, Instant.now(), "https://google.com", "curl/8");
    }

    @Test
    void recordOnlyQueuesAndFlushWritesInBatches() {
        ClickRecorder recorder = recorder(100, 2);
        for (int i = 0; i < 5; i++) {
            recorder.record(click());
        }
        verify(jdbc, never()).batchUpdate(anyString(), any(List.class), anyInt(), any(ParameterizedPreparedStatementSetter.class));
        assertThat(recorder.pendingCount()).isEqualTo(5);

        recorder.flush();

        // 5 clicks with batch size 2 -> batches of 2, 2, 1
        verify(jdbc, times(3)).batchUpdate(anyString(), any(List.class), anyInt(), any(ParameterizedPreparedStatementSetter.class));
        assertThat(recorder.pendingCount()).isZero();
    }

    @Test
    void dropsInsteadOfBlockingWhenFull() {
        ClickRecorder recorder = recorder(2, 10);
        recorder.record(click());
        recorder.record(click());
        recorder.record(click());

        assertThat(recorder.pendingCount()).isEqualTo(2);
        assertThat(recorder.droppedCount()).isEqualTo(1);
    }

    @Test
    void emptyQueueWritesNothing() {
        recorder(10, 10).flush();
        verify(jdbc, never()).batchUpdate(anyString(), argThat((List<?> l) -> true), anyInt(), any(ParameterizedPreparedStatementSetter.class));
    }
}
