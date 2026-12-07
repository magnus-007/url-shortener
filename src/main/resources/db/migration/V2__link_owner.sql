-- Who created the link: the user id the API gateway sends in X-User-Id.
-- NULL for links created without the gateway (or before this migration); anyone may manage those.
ALTER TABLE short_urls ADD COLUMN owner_id VARCHAR(64);
CREATE INDEX idx_short_urls_owner ON short_urls (owner_id);
