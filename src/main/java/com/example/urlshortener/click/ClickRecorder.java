package com.example.urlshortener.click;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

import com.example.urlshortener.config.AppProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Records clicks without slowing redirects down.
 *
 * <p>The redirect thread only does a non-blocking {@code offer} onto a bounded in-memory queue
 * (a few hundred nanoseconds). A scheduled task drains the queue every second, parses the
 * User-Agent and Referer, and writes the clicks with one JDBC batch insert per batch.
 *
 * <p>Trade-off: if the queue is full the click is dropped (and counted) rather than making the
 * user wait, and clicks still in memory are lost if the process is killed. The queue is
 * flushed on graceful shutdown. For exact counts across crashes, swap the in-memory queue for
 * a Redis Stream or Kafka topic; the rest of the design stays the same.
 */
@Component
public class ClickRecorder {

    private static final Logger log = LoggerFactory.getLogger(ClickRecorder.class);
    private static final String INSERT =
            "INSERT INTO clicks (short_url_id, clicked_at, referrer, device) VALUES (?, ?, ?, ?)";

    private final BlockingQueue<ClickEvent> queue;
    private final int batchSize;
    private final JdbcTemplate jdbc;
    private final AtomicLong dropped = new AtomicLong();

    public ClickRecorder(JdbcTemplate jdbc, AppProperties properties) {
        this.jdbc = jdbc;
        this.queue = new ArrayBlockingQueue<>(properties.clicks().queueCapacity());
        this.batchSize = properties.clicks().batchSize();
    }

    /** Called on the redirect path. Never blocks and never throws. */
    public void record(ClickEvent event) {
        if (!queue.offer(event)) {
            long total = dropped.incrementAndGet();
            if (total % 1000 == 1) {
                log.warn("Click queue full; {} clicks dropped so far", total);
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.clicks.flush-interval-ms:1000}")
    public void flush() {
        List<ClickEvent> batch = new ArrayList<>(batchSize);
        while (queue.drainTo(batch, batchSize) > 0) {
            try {
                write(batch);
            } catch (RuntimeException e) {
                log.error("Failed to write {} clicks; they are lost", batch.size(), e);
            }
            batch.clear();
        }
    }

    @PreDestroy
    void flushOnShutdown() {
        flush();
    }

    public long droppedCount() {
        return dropped.get();
    }

    public int pendingCount() {
        return queue.size();
    }

    private void write(List<ClickEvent> batch) {
        jdbc.batchUpdate(INSERT, batch, batch.size(), (ps, e) -> {
            ps.setLong(1, e.shortUrlId());
            ps.setTimestamp(2, Timestamp.from(e.clickedAt()));
            ps.setString(3, Referrers.hostOf(e.referer()));
            ps.setString(4, DeviceType.fromUserAgent(e.userAgent()).name());
        });
    }
}
