package com.example.urlshortener.error;

import org.springframework.http.HttpStatus;

/** An expected error with an HTTP status and an {@link ErrorCode}; rendered by {@link GlobalExceptionHandler}. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final ErrorCode errorCode;

    public ApiException(HttpStatus status, ErrorCode errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    public HttpStatus getStatus() { return status; }
    public ErrorCode getErrorCode() { return errorCode; }

    public static ApiException notFound(String code) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.LINK_NOT_FOUND, "No link found for code '" + code + "'");
    }

    public static ApiException expired(String code) {
        return new ApiException(HttpStatus.GONE, ErrorCode.LINK_EXPIRED, "Link '" + code + "' has expired");
    }

    public static ApiException deactivated(String code) {
        return new ApiException(HttpStatus.GONE, ErrorCode.LINK_DEACTIVATED, "Link '" + code + "' has been deactivated");
    }

    public static ApiException notOwner(String code) {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NOT_OWNER, "Link '" + code + "' belongs to another user");
    }

    public static ApiException aliasTaken(String alias) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.ALIAS_TAKEN, "Alias '" + alias + "' is already taken");
    }
}
