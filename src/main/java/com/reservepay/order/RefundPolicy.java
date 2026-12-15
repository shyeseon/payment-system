package com.reservepay.order;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 환불 규정 — 설계서 16.2 #1. 모든 식당 동일, 주문에 복사한 스냅샷으로 계산 (4.4).
 * 기본: 2일 전까지 100%, 1일 전 50%, 당일·노쇼 0%.
 */
public final class RefundPolicy {

    public static final String DEFAULT_RULE_JSON =
            "{\"rates\":[{\"daysBefore\":2,\"ratePct\":100},{\"daysBefore\":1,\"ratePct\":50},{\"daysBefore\":0,\"ratePct\":0}]}";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RefundPolicy() {}

    /** 취소 시점 기준 환불액. 원 단위 절사 */
    public static long refundAmount(String ruleJson, long deposit, LocalDate slotDate, LocalDate today) {
        long daysBefore = ChronoUnit.DAYS.between(today, slotDate);
        int ratePct = rateFor(ruleJson, daysBefore);
        return deposit * ratePct / 100;
    }

    static int rateFor(String ruleJson, long daysUntilSlot) {
        try {
            JsonNode rates = MAPPER.readTree(ruleJson).path("rates");
            List<JsonNode> list = new ArrayList<>();
            rates.forEach(list::add);
            list.sort(Comparator.comparingInt((JsonNode n) -> n.path("daysBefore").asInt()).reversed());
            for (JsonNode n : list) {
                if (daysUntilSlot >= n.path("daysBefore").asInt()) {
                    return n.path("ratePct").asInt();
                }
            }
            return 0;
        } catch (Exception e) {
            throw new IllegalStateException("환불 규정 스냅샷이 깨짐: " + ruleJson, e);
        }
    }

    /** 수수료: 건별 계산, 원 미만 절사 — 설계서 16.2 #3 */
    public static long fee(long gross, int feeRateBps) {
        return gross * feeRateBps / 10_000;
    }
}
