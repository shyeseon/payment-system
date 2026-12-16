package com.reservepay.core.exception;

import java.util.Map;

public class ApiException extends RuntimeException {
    public final ErrorCode errorCode;
    public final Map<String, Object> details;

    public ApiException(ErrorCode errorCode) {
        this(errorCode, Map.of());
    }

    public ApiException(ErrorCode errorCode, Map<String, Object> details) {
        super(errorCode.code() + " " + errorCode.message());
        this.errorCode = errorCode;
        this.details = details;
    }
}
