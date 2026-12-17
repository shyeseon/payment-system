package com.reservepay.settlement.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.reservepay.contracts.Reservations;
import com.reservepay.contracts.Reservations.RestaurantInfo;
import com.reservepay.core.exception.ApiException;
import com.reservepay.settlement.mapper.SettlementMapper;
import com.reservepay.settlement.model.Ledger;
import com.reservepay.settlement.model.MonthlyStatement;
import com.reservepay.settlement.model.Payout;
import com.reservepay.settlement.model.Statement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatementServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 21);

    private final SettlementMapper mapper = mock(SettlementMapper.class);
    private final Reservations reservations = mock(Reservations.class);
    private final StatementService service = new StatementService(mapper, reservations);

    @Test
    void CSV에_합계가_있고_식당_이름이_수식으로_실행되지_않는다() {
        Statement statement = new Statement(payout("DONE"), "=HYPERLINK(\"x\",1)", List.of(
                ledger(11L, "NOSHOW_PENALTY", 20_000, 600), ledger(12L, "AUTO_PAYMENT", 30_000, 900)));
        String csv = StatementService.toCsv(statement);
        assertTrue(csv.startsWith("\uFEFF정산서 번호,ST-20261221-7\r\n"), csv);
        assertTrue(csv.contains("식당,\"'=HYPERLINK(\"\"x\"\",1)\"\r\n"), csv);
        assertTrue(csv.contains("2026-12-17,11,노쇼 위약금,20000,600,19400\r\n"), csv);
        assertTrue(csv.endsWith("합계,,,50000,1500,48500\r\n"), csv);
    }

    @Test
    void 남의_식당_정산서와_실패한_지급은_볼_수_없다() {
        when(mapper.findPayout(7L)).thenReturn(payout("DONE"));
        when(mapper.findPayout(8L)).thenReturn(payout("FAILED"));
        when(reservations.findRestaurant(1L)).thenReturn(new RestaurantInfo(1L, 3L, "하나"));
        when(reservations.findRestaurantByOwner(3L)).thenReturn(new RestaurantInfo(1L, 3L, "하나"));
        when(reservations.findRestaurantByOwner(4L)).thenReturn(new RestaurantInfo(2L, 4L, "둘"));
        assertEquals("하나", service.findForOwner(3L, 7L).restaurantName());
        assertEquals("COM-0004", assertThrows(ApiException.class, () -> service.findForOwner(4L, 7L)).errorCode.code());
        assertEquals("STL-5002", assertThrows(ApiException.class, () -> service.find(8L)).errorCode.code());
    }

    @Test
    void 월별_정산서는_그_달_1일부터_말일까지이고_지급_상태별_합이_지급액과_같다() {
        when(reservations.findRestaurantByOwner(3L)).thenReturn(new RestaurantInfo(1L, 3L, "하나"));
        when(mapper.findLedgers(1L, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28))).thenReturn(List.of(
                ledger(11L, "NOSHOW_PENALTY", 20_000, 600), ledger(12L, "AUTO_PAYMENT", 30_000, 900),
                ledger(13L, "NOSHOW_PENALTY", 10_000, 300, "PENDING"), ledger(14L, "AUTO_PAYMENT", 5_000, 150, "HOLD")));
        MonthlyStatement statement = service.findMonthlyForOwner(3L, YearMonth.of(2027, 2));
        assertEquals(48_500, statement.netOf("PAID"));
        assertEquals(63_050, statement.total().netSum());
        assertEquals(63_050, statement.netOf("PAID") + statement.netOf("PENDING") + statement.netOf("HOLD"));
        String csv = StatementService.toCsv(statement);
        assertTrue(csv.startsWith("\uFEFF정산 월,2027-02\r\n"), csv);
        assertTrue(csv.contains("노쇼 위약금,2,30000,900,29100\r\n"), csv);
        assertTrue(csv.contains("합계,4,65000,1950,63050\r\n"), csv);
        assertTrue(csv.contains("2026-12-17,13,노쇼 위약금,10000,300,9700,지급 예정,2026-12-21\r\n"), csv);
    }

    @Test
    void 식당이_없으면_월별_정산서도_없다() {
        assertEquals("COM-0004", assertThrows(ApiException.class,
                () -> service.findMonthlyForOwner(9L, YearMonth.of(2027, 2))).errorCode.code());
    }

    private static Payout payout(String status) {
        return new Payout(7L, 1L, DAY, 48_500L, status, null, null);
    }

    private static Ledger ledger(Long orderId, String type, long gross, long fee) {
        return ledger(orderId, type, gross, fee, "PAID");
    }

    private static Ledger ledger(Long orderId, String type, long gross, long fee, String status) {
        return new Ledger(orderId, 1L, orderId, null, type, gross, fee, gross - fee, DAY.minusDays(4), DAY, status,
                "PAID".equals(status) ? 7L : null, null);
    }
}
