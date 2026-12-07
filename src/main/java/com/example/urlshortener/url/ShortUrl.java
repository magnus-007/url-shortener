package com.example.urlshortener.url;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "short_urls")
public class ShortUrl {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String code;

    @Column(name = "long_url", nullable = false, length = 2048)
    private String longUrl;

    @Column(name = "custom_alias", nullable = false)
    private boolean customAlias;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** User id from the gateway's X-User-Id header; null if created without one. */
    @Column(name = "owner_id", length = 64)
    private String ownerId;

    protected ShortUrl() {
    }

    public ShortUrl(String code, String longUrl, boolean customAlias, Instant createdAt, Instant expiresAt) {
        this(code, longUrl, customAlias, createdAt, expiresAt, null);
    }

    public ShortUrl(String code, String longUrl, boolean customAlias, Instant createdAt, Instant expiresAt, String ownerId) {
        this.ownerId = ownerId;
        this.code = code;
        this.longUrl = longUrl;
        this.customAlias = customAlias;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /** A link without an owner can be managed by anyone; otherwise only by its owner. */
    public boolean isManageableBy(String userId) {
        return ownerId == null || ownerId.equals(userId);
    }

    public boolean isExpiredAt(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    public void deactivate(Instant now) {
        this.active = false;
        this.deletedAt = now;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getLongUrl() { return longUrl; }
    public boolean isCustomAlias() { return customAlias; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public String getOwnerId() { return ownerId; }

    /** For tests and mapping only. */
    void setId(Long id) { this.id = id; }
}
