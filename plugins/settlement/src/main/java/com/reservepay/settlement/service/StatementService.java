package com.reservepay.settlement.service;

import com.reservepay.contracts.Reservations;
import com.reservepay.contracts.Reservations.RestaurantInfo;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.settlement.mapper.SettlementMapper;
import com.reservepay.settlement.model.Ledger;
import com.reservepay.settlement.model.MonthlyRow;
import com.reservepay.settlement.model.MonthlyStatement;
import com.reservepay.settlement.model.Payout;
import com.reservepay.settlement.model.SettlementErrors;
import com.reservepay.settlement.model.Statement;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/** 식당별 정산서: 지급 한 건의 내역과 한 달 치 내역 — 명세 2장, 16.6 */
@Service
public class StatementService {

    private static final Map<String, String> ENTRY_TYPE_NAMES = Map.of(
            "NOSHOW_PENALTY", "노쇼 위약금", "LATE_CANCEL_PENALTY", "취소 위약금", "AUTO_PAYMENT", "자동결제 식사비");
    private static final Map<String, String> STATUS_NAMES = Map.of(
            "PAID", "지급 완료", "PENDING", "지급 예정", "HOLD", "보류");

    private final SettlementMapper settlementMapper;
    private final Reservations reservations;

    public StatementService(SettlementMapper settlementMapper, Reservations reservations) {
        this.settlementMapper = settlementMapper;
        this.reservations = reservations;
    }

    /** 사장님은 자기 식당의 정산서만 볼 수 있다 — 명세 13.3 */
    public Statement findForOwner(Long ownerMemberId, Long payoutId) {
        RestaurantInfo restaurant = reservations.findRestaurantByOwner(ownerMemberId);
        Statement statement = find(payoutId);
        if (restaurant == null || !restaurant.id().equals(statement.payout().restaurantId())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return statement;
    }

    public Statement find(Long payoutId) {
        Payout payout = settlementMapper.findPayout(payoutId);
        if (payout == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (!"DONE".equals(payout.status())) {
            throw new ApiException(SettlementErrors.STL_5002);
        }
        return new Statement(payout, reservations.findRestaurant(payout.restaurantId()).name(),
                settlementMapper.findLedgersByPayout(payoutId));
    }

    public MonthlyStatement findMonthlyForOwner(Long ownerMemberId, YearMonth month) {
        return monthly(reservations.findRestaurantByOwner(ownerMemberId), month);
    }

    public MonthlyStatement findMonthly(Long restaurantId, YearMonth month) {
        return monthly(reservations.findRestaurant(restaurantId), month);
    }

    private MonthlyStatement monthly(RestaurantInfo restaurant, YearMonth month) {
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return new MonthlyStatement(restaurant.id(), restaurant.name(), month,
                settlementMapper.findLedgers(restaurant.id(), month.atDay(1), month.atEndOfMonth()));
    }

    public static String toCsv(Statement s) {
        Stream<List<Object>> head = Stream.of(
                List.of("정산서 번호", s.number()),
                List.of("식당", s.restaurantName()),
                List.of("지급일", s.payout().payoutDate()),
                List.of(),
                List.of("정산 기준일", "주문 번호", "종류", "금액", "수수료", "지급액"));
        Stream<List<Object>> lines = s.ledgers().stream().map(StatementService::toRow);
        Stream<List<Object>> total = Stream.of(
                List.of("합계", "", "", s.grossTotal(), s.feeTotal(), s.payout().amount()));
        return join(Stream.of(head, lines, total).flatMap(rows -> rows));
    }

    public static String toCsv(MonthlyStatement s) {
        MonthlyRow total = s.total();
        Stream<List<Object>> head = Stream.of(
                List.of("정산 월", s.month()),
                List.of("식당", s.restaurantName()),
                List.of("지급 완료", s.netOf("PAID")),
                List.of("지급 예정", s.netOf("PENDING")),
                List.of("보류", s.netOf("HOLD")),
                List.of(),
                List.of("종류", "건수", "금액", "수수료", "지급액"));
        Stream<List<Object>> summary = s.byType().stream().map(r -> toRow(entryTypeName(r.entryType()), r));
        Stream<List<Object>> detailHead = Stream.of(
                toRow("합계", total),
                List.of(),
                List.of("정산 기준일", "주문 번호", "종류", "금액", "수수료", "지급액", "상태", "지급 예정일"));
        Stream<List<Object>> lines = s.ledgers().stream().map(l -> Stream.concat(toRow(l).stream(),
                Stream.of(STATUS_NAMES.getOrDefault(l.status(), l.status()), l.dueDate())).toList());
        return join(Stream.of(head, summary, detailHead, lines).flatMap(rows -> rows));
    }

    /** 엑셀에서 바로 열리는 CSV. 맨 앞의 BOM이 없으면 엑셀에서 한글이 깨진다 */
    private static String join(Stream<List<Object>> rows) {
        return rows.map(row -> row.stream().map(StatementService::cell).collect(Collectors.joining(",")))
                .collect(Collectors.joining("\r\n", "\uFEFF", "\r\n"));
    }

    private static List<Object> toRow(Ledger l) {
        return List.of(l.eventDate(), l.orderId(), entryTypeName(l.entryType()),
                l.grossAmount(), l.feeAmount(), l.netAmount());
    }

    private static List<Object> toRow(String name, MonthlyRow r) {
        return List.of(name, r.entryCount(), r.grossSum(), r.feeSum(), r.netSum());
    }

    private static String entryTypeName(String entryType) {
        return ENTRY_TYPE_NAMES.getOrDefault(entryType, entryType);
    }

    /** 식당 이름은 사장님이 정하므로 =, +, -, @ 등으로 시작하면 엑셀이 수식으로 실행하지 않게 막는다 */
    private static String cell(Object value) {
        String text = value.toString();
        if (value instanceof String && !text.isEmpty() && "=+-@\t\r\n".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        return text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")
                ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }
}
