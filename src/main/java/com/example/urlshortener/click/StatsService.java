package com.example.urlshortener.click;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.example.urlshortener.click.StatsResponse.DailyCount;
import com.example.urlshortener.click.StatsResponse.NamedCount;
import com.example.urlshortener.url.ShortUrl;
import com.example.urlshortener.url.ShortUrlService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Aggregates clicks with plain SQL on the (short_url_id, clicked_at) index. Days are UTC.
 * At very high volume, replace these queries with a daily roll-up table filled by the recorder.
 */
@Service
public class StatsService {

    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 365;
    static final String DIRECT = "(direct)";
    private static final int TOP_REFERRERS = 10;

    private final JdbcTemplate jdbc;
    private final ShortUrlService urls;
    private final Clock clock;

    public StatsService(JdbcTemplate jdbc, ShortUrlService urls, Clock clock) {
        this.jdbc = jdbc;
        this.urls = urls;
        this.clock = clock;
    }

    /** Stats for a link the caller may manage, including expired or deactivated ones. */
    public StatsResponse stats(String code, int days, String callerId) {
        ShortUrl url = urls.findManageable(code, callerId);
        long id = url.getId();

        Long total = jdbc.queryForObject("SELECT count(*) FROM clicks WHERE short_url_id = ?", Long.class, id);

        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate from = today.minusDays(days - 1L);
        Map<LocalDate, Long> perDay = new HashMap<>();
        jdbc.query("""
                SELECT (clicked_at AT TIME ZONE 'UTC')::date AS day, count(*) AS c
                FROM clicks
                WHERE short_url_id = ? AND clicked_at >= ?
                GROUP BY day""",
                rs -> { perDay.put(rs.getObject("day", Date.class).toLocalDate(), rs.getLong("c")); },
                id, Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant()));
        List<DailyCount> daily = new ArrayList<>(days);
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            daily.add(new DailyCount(d, perDay.getOrDefault(d, 0L)));   // days without clicks show 0
        }

        List<NamedCount> referrers = jdbc.query("""
                SELECT COALESCE(referrer, ?) AS name, count(*) AS c
                FROM clicks WHERE short_url_id = ?
                GROUP BY name ORDER BY c DESC, name LIMIT ?""",
                (rs, n) -> new NamedCount(rs.getString("name"), rs.getLong("c")),
                DIRECT, id, TOP_REFERRERS);

        List<NamedCount> devices = jdbc.query("""
                SELECT device AS name, count(*) AS c
                FROM clicks WHERE short_url_id = ?
                GROUP BY device ORDER BY c DESC, device""",
                (rs, n) -> new NamedCount(rs.getString("name"), rs.getLong("c")),
                id);

        return new StatsResponse(code, total == null ? 0 : total, days, daily, referrers, devices);
    }
}
