package com.example.urlshortener.error;

/** Machine-readable error codes, returned in the {@code errorCode} field of every error response. */
public enum ErrorCode {
    VALIDATION_FAILED,
    MALFORMED_REQUEST,
    INVALID_URL,
    INVALID_ALIAS,
    ALIAS_TAKEN,
    LINK_NOT_FOUND,
    LINK_EXPIRED,
    LINK_DEACTIVATED,
    NOT_OWNER,
    NOT_FOUND,
    METHOD_NOT_ALLOWED,
    UNSUPPORTED_MEDIA_TYPE,
    NOT_ACCEPTABLE,
    BAD_REQUEST,
    INTERNAL_ERROR
}
