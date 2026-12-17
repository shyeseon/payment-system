package com.reservepay.settlement.model;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 월별 정산서: 정산 기준일이 그 달인 원장 전체. 기준은 월 집계(16.6)와 같다.
 * 월말 건은 다음 달에 지급되므로 그 달에 입금된 금액과는 다를 수 있다
 */
public record MonthlyStatement(Long restaurantId, String restaurantName, YearMonth month, List<Ledger> ledgers) {

    /** 종류별 합계 */
    public List<MonthlyRow> byType() {
        Map<String, List<Ledger>> groups = ledgers.stream()
                .collect(Collectors.groupingBy(Ledger::entryType, TreeMap::new, Collectors.toList()));
        return groups.entrySet().stream().map(e -> toRow(e.getKey(), e.getValue())).toList();
    }

    public MonthlyRow total() {
        return toRow(null, ledgers);
    }

    /** status: PAID | PENDING | HOLD */
    public long netOf(String status) {
        return ledgers.stream().filter(l -> l.status().equals(status)).mapToLong(Ledger::netAmount).sum();
    }

    private MonthlyRow toRow(String entryType, List<Ledger> rows) {
        return new MonthlyRow(restaurantId, entryType, rows.stream().mapToLong(Ledger::grossAmount).sum(),
                rows.stream().mapToLong(Ledger::feeAmount).sum(), rows.stream().mapToLong(Ledger::netAmount).sum(),
                (long) rows.size());
    }
}
