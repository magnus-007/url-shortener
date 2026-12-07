# URL Shortener

A URL shortener API built with Java 21, Spring Boot 4, PostgreSQL, and Redis.

It shortens URLs, supports custom aliases and expiry dates, redirects quickly from a Redis cache, records clicks without slowing redirects, and serves per-link stats.

> **Login and rate limiting live in the [API gateway](https://github.com/magnus-007/api-gateway).** In the full setup, clients only ever talk to the gateway. It checks their token, applies rate limits, and forwards requests here with the user's id in `X-User-Id`. To run everything together (gateway, this service, and their databases), use the gateway repo's `docker compose up`. This repo's compose file runs the shortener on its own, without auth.

## Quick start

```bash
docker compose up --build
```

| What | Where |
|---|---|
| API | http://localhost:8080 |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |
| Health | http://localhost:8080/actuator/health |

```bash
# Shorten
curl -s -X POST localhost:8080/api/urls -H 'Content-Type: application/json' \
  -d '{"url":"https://example.com/some/very/long/path"}'
# -> 201 {"code":"aZ3k9Qx","shortUrl":"http://localhost:8080/aZ3k9Qx", ...}

# Custom alias with expiry
curl -s -X POST localhost:8080/api/urls -H 'Content-Type: application/json' \
  -d '{"url":"https://example.com","customAlias":"my-link","expiresAt":"2027-01-31T23:59:59Z"}'

# Redirect
curl -i localhost:8080/my-link            # -> 302, Location: https://example.com

# Stats (clicks show up about 1 second after the redirect)
curl -s 'localhost:8080/api/urls/my-link/stats?days=7'

# Deactivate
curl -i -X DELETE localhost:8080/api/urls/my-link   # -> 204; the redirect now returns 410
```

## API

| Method | Path | Success | Errors |
|---|---|---|---|
| `POST` | `/api/urls` | `201` + `Location` header | `400` invalid URL, alias or expiry; `409` alias taken |
| `GET` | `/{code}` | `302` to the long URL | `404` unknown; `410` expired or deactivated |
| `GET` | `/api/urls/{code}` | `200` link details | `403` not your link; `404` |
| `GET` | `/api/urls/{code}/stats?days=30` | `200` stats | `400` days outside 1-365; `403`; `404` |
| `DELETE` | `/api/urls/{code}` | `204` (also when the link is already deactivated) | `403`; `404` |

**Ownership.** When a request carries `X-User-Id` (set by the gateway), the new link records that user as its owner. Only the owner can read its details, see its stats, or delete it; anyone else gets `403 NOT_OWNER`. Links created without the header have no owner and anyone can manage them. Redirects are always public. The header is trusted as-is, which is safe only because the service is reachable only through the gateway, which strips any `X-User-*` header a client sends.

**Create request**

```json
{ "url": "https://example.com/long", "customAlias": "my-link", "expiresAt": "2027-01-31T23:59:59Z" }
```

`customAlias` and `expiresAt` are optional. An alias is 3-32 characters: letters, digits, `-` or `_`. Names the app uses itself, such as `api`, `actuator`, and `swagger-ui`, are reserved. `expiresAt` must be in the future.

**Stats response**

```json
{
  "code": "my-link",
  "totalClicks": 3,
  "days": 7,
  "clicksPerDay": [ { "date": "2026-12-01", "clicks": 0 }, "...", { "date": "2026-12-07", "clicks": 3 } ],
  "topReferrers": [ { "name": "google.com", "clicks": 2 }, { "name": "(direct)", "clicks": 1 } ],
  "devices": [ { "name": "MOBILE", "clicks": 2 }, { "name": "DESKTOP", "clicks": 1 } ]
}
```

`clicksPerDay` covers the last `days` UTC days, oldest first, with zeros for days that had no clicks. `topReferrers` holds the top 10 referrer hosts (`www.` removed). Clicks with no `Referer` header count as `(direct)`. Device is one of `DESKTOP`, `MOBILE`, `TABLET`, `BOT` or `UNKNOWN`, guessed from the User-Agent.

### Error format

Every error, including Spring's own (unknown path, wrong method, bad JSON), uses the same [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem-detail shape with `Content-Type: application/problem+json`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Request validation failed",
  "instance": "/api/urls",
  "errorCode": "VALIDATION_FAILED",
  "timestamp": "2026-12-07T10:15:30Z",
  "errors": [ { "field": "url", "message": "url is required" } ]
}
```

`errorCode` is stable and meant for clients to check: `VALIDATION_FAILED`, `MALFORMED_REQUEST`, `INVALID_URL`, `INVALID_ALIAS`, `ALIAS_TAKEN`, `LINK_NOT_FOUND`, `LINK_EXPIRED`, `LINK_DEACTIVATED`, `NOT_OWNER`, `NOT_FOUND`, `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`, `INTERNAL_ERROR`. `errors` appears only on validation failures.

## Design

### Architecture

```mermaid
flowchart LR
    C[Client] -->|POST /api/urls| API
    C -->|GET /code| API
    subgraph API[Spring Boot app]
        UC[UrlController] --> S[ShortUrlService]
        RC[RedirectController] --> S
        RC -->|offer, non-blocking| Q[(In-memory click queue)]
        F[ClickRecorder flusher<br/>every 1s] -->|drain| Q
        ST[StatsService]
        UC --> ST
    end
    S -->|1. lookup url:code| R[(Redis<br/>LRU cache)]
    S -->|2. on miss| P[(PostgreSQL<br/>short_urls)]
    F -->|batch INSERT| PC[(PostgreSQL<br/>clicks)]
    ST -->|aggregate SQL| PC
```

### Redirect path

```mermaid
sequenceDiagram
    participant U as Browser
    participant A as App
    participant R as Redis
    participant P as Postgres
    participant Q as Click queue
    U->>A: GET /aZ3k9Qx
    A->>R: HGETALL url:aZ3k9Qx
    alt cache hit
        R-->>A: id, url, expiry
    else cache miss
        A->>P: SELECT ... WHERE code = ?
        P-->>A: row (or 404 / 410)
        A->>R: HSET + EXPIRE (only active links)
    end
    A->>A: expired? then 410
    A->>Q: offer(click)  (never blocks)
    A-->>U: 302 Location: long URL
    Note over Q,P: Separately, every second:<br/>drain the queue, parse UA and Referer,<br/>batch INSERT into clicks
```

### Decisions

**Code generation.** Codes are 7 random base62 characters from `SecureRandom`, about 3.5 trillion possibilities. A unique code is guaranteed by a pre-insert check, a retry on collision (up to 5 attempts), and a `UNIQUE` constraint in Postgres that settles races between concurrent requests. I chose random codes over base62 of the row ID for two reasons:
- Codes can't be guessed or enumerated, so `/abc124` doesn't reveal the link created after `/abc123`.
- Generated codes and custom aliases share one namespace with no special cases. With ID-based codes, a user could claim an alias that some future ID would encode to.

The code length is configurable with `app.code-length`.

**Caching.** Redis is a cache-aside store, holding a hash `url:{code}` with fields `{id, url, exp}`:
- Only active links are cached.
- The TTL is 24 hours, but never later than the link's expiry, so a cached entry can't outlive the link. The expiry is also checked on every cache hit.
- Redis runs with `maxmemory-policy allkeys-lru`. Under memory pressure it keeps the codes that are read most, which is how popular codes stay cached without a separate popularity tracker.
- Deleting a link commits the change in Postgres first, then evicts the cache entry.
- If Redis is down or slow (200 ms timeout), the app logs it and reads from Postgres. Redirects get slower but keep working.

**Asynchronous click recording.** The redirect thread only puts a small event on a bounded in-memory queue (`ArrayBlockingQueue.offer`, which never blocks). A scheduled flusher drains the queue every second, parses the User-Agent and Referer off the request path, and writes clicks with JDBC batch inserts. The trade-offs are deliberate:
- If the queue is full (100k events), the click is dropped and counted instead of making the user wait.
- Clicks still in memory are lost if the process is killed. The queue is flushed on a graceful shutdown.
- If exact counts across crashes become a requirement, replace the queue with a Redis Stream or a Kafka topic. The producer and consumer stay the same.

**Deletion is a soft delete.** A deleted link returns `410 Gone` rather than `404`, because the resource existed and was removed on purpose. The link keeps its stats and its code is never reused, so an old shared link can't start pointing somewhere new.

**Validation.** Bean Validation checks the request's shape: required URL, length limits, alias pattern, and a future expiry. `UrlValidator` then checks meaning:
- The URL must be absolute and use `http` or `https`.
- It must have a real host, not `javascript:` or `ftp:`.
- It can't point back at the shortener itself, which would cause a redirect loop.
- Aliases can't use reserved app paths.

The redirect route only matches `[A-Za-z0-9_-]{1,32}`, so paths like `/favicon.ico` and `/swagger-ui.html` never reach it.

**Stats.** Stats are plain SQL aggregates over `clicks`, served by an index on `(short_url_id, clicked_at)`. Days are computed in UTC. At very high volume, the next step is a daily roll-up table that the flusher fills.

### Data model

```mermaid
erDiagram
    short_urls ||--o{ clicks : has
    short_urls {
        bigint id PK
        varchar code UK "generated or custom"
        varchar long_url
        boolean custom_alias
        boolean active
        timestamptz created_at
        timestamptz expires_at "nullable"
        timestamptz deleted_at "nullable"
        varchar owner_id "X-User-Id of the creator, nullable"
    }
    clicks {
        bigint id PK
        bigint short_url_id FK
        timestamptz clicked_at
        varchar referrer "host, NULL = direct"
        varchar device
    }
```

Flyway manages the schema (`src/main/resources/db/migration`). Hibernate runs with `ddl-auto=validate`, so it checks the schema but never changes it.

## Tests

```bash
mvn test
```

| Suite | What it covers | Needs Docker |
|---|---|---|
| `CodeGeneratorTest`, `UrlValidatorTest`, `DeviceTypeTest`, `ReferrersTest` | Code format and uniqueness; URL and alias rules; User-Agent and referrer parsing | No |
| `ShortUrlServiceTest` | Collision retries, alias conflicts and races, cache hit and miss, expiry, deactivation, ownership | No |
| `ClickRecorderTest` | Batching, never blocking, dropping when full | No |
| `WebLayerTest` | Status codes, `Location` header, and the shared error format for every error type | No |
| `UrlShortenerIntegrationTest` | End to end against real Postgres and Redis (Testcontainers): shorten, redirect, caching, cache TTL capped at expiry, 409, 410 after expiry, delete with cache eviction, async stats, ownership, OpenAPI | **Yes** |

The integration test is marked `@Testcontainers(disabledWithoutDocker = true)`. Without Docker it is reported as skipped, not failed. On macOS, start Docker Desktop (or Colima) before running it.

## Running locally without the app container

```bash
docker compose up -d postgres redis
mvn spring-boot:run
```

| Variable | Default |
|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/shortener` |
| `DB_USER` / `DB_PASSWORD` | `shortener` / `shortener` |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` |
| `APP_BASE_URL` | `http://localhost:8080` (used to build `shortUrl`) |

The other settings (`app.code-length`, `app.cache-ttl`, and `app.clicks.*`) are in `application.yml`.

## Project layout

```
src/main/java/com/example/urlshortener
├── config/   AppProperties (app.* settings), Clock and OpenAPI beans
├── url/      entity, repository, service, cache, validator, code generator, controllers
├── click/    async ClickRecorder, StatsService, device and referrer parsing
└── error/    ApiException, ErrorCode, GlobalExceptionHandler (single error format)
```

## Out of scope

Authentication and rate limiting are handled by the [API gateway](https://github.com/magnus-007/api-gateway). There is no frontend: use Swagger UI or Postman.

Possible next steps:
- Durable click pipeline (Redis Streams or Kafka).
- Daily stats roll-ups.
- Short-lived negative caching of unknown codes, to absorb scans.
- A scheduled job to purge expired links.
