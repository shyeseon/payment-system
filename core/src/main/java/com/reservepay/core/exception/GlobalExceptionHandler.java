package com.reservepay.core.exception;

import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 응답 형식 통일: code, message, action, traceId, details — 명세 14장 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(ApiException e) {
        if (e.errorCode.httpStatus() >= 500) {
            log.error("api error {}", e.errorCode.code(), e);
        }
        return toResponse(e.errorCode, e.details);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException e) {
        Map<String, Object> details = new HashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(f -> details.put(f.getField(), f.getDefaultMessage()));
        return toResponse(ErrorCode.COM_0001, details);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoResource(NoResourceFoundException e) {
        return toResponse(ErrorCode.COM_0004, Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnknown(Exception e) {
        log.error("unhandled error", e);
        return toResponse(ErrorCode.COM_0999, Map.of());
    }

    private ResponseEntity<Map<String, Object>> toResponse(ErrorCode code, Map<String, Object> details) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", code.code());
        body.put("message", code.message());
        body.put("action", code.action());
        body.put("traceId", MDC.get("traceId"));
        body.put("details", details);
        return ResponseEntity.status(code.httpStatus()).body(body);
    }
}
