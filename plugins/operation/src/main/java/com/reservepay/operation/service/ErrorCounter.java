package com.reservepay.operation.service;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 오류 응답을 코드별로 센다 — 명세 15장. 공통 예외 처리기가 만든 응답 본문을 지나가며 보기만 한다.
 * 서버를 다시 띄우면 0부터 다시 세고, 서버마다 따로 센다
 */
@RestControllerAdvice
public class ErrorCounter implements ResponseBodyAdvice<Object> {

    private final ConcurrentHashMap<String, LongAdder> byCode = new ConcurrentHashMap<>();
    private final long[] serverErrorsByMinute = new long[2]; // {분, 그 분의 5xx 수}
    private long previousMinuteErrors;

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof Map<?, ?> map && map.get("code") instanceof String code && map.containsKey("traceId")) {
            byCode.computeIfAbsent(code, k -> new LongAdder()).increment();
            if (response instanceof ServletServerHttpResponse servlet
                    && servlet.getServletResponse().getStatus() >= 500) {
                countServerError();
            }
        }
        return body;
    }

    public Map<String, Long> countsByCode() {
        Map<String, Long> counts = new TreeMap<>();
        byCode.forEach((code, count) -> counts.put(code, count.sum()));
        return counts;
    }

    /** 바로 앞의 1분 동안 나간 5xx 응답 수 */
    public synchronized long serverErrorsLastMinute() {
        roll();
        return previousMinuteErrors;
    }

    private synchronized void countServerError() {
        roll();
        serverErrorsByMinute[1]++;
    }

    private void roll() {
        long minute = System.currentTimeMillis() / 60_000;
        if (serverErrorsByMinute[0] != minute) {
            previousMinuteErrors = serverErrorsByMinute[0] == minute - 1 ? serverErrorsByMinute[1] : 0;
            serverErrorsByMinute[0] = minute;
            serverErrorsByMinute[1] = 0;
        }
    }
}
