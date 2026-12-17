package com.reservepay.settlement.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.PaymentRecords;
import com.reservepay.contracts.Points;
import com.reservepay.settlement.mapper.SettlementMapper;
import com.reservepay.settlement.model.DailyBalance;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class BalanceServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 16);
    private static final LocalDate PREV = DAY.minusDays(1);

    private final SettlementMapper mapper = mock(SettlementMapper.class);
    private final PaymentRecords records = mock(PaymentRecords.class);
    private final OperationLog operationLog = mock(OperationLog.class);
    private final BalanceService service = new BalanceService(mapper, records,
            new StaticListableBeanFactory().getBeanProvider(Points.class), mock(ReconService.class), operationLog,
            new TransactionTemplate(mock(PlatformTransactionManager.class)));

    @BeforeEach
    void 당일_결제_5만원_환불_2만원() {
        when(records.totalApprovedUntil(PREV)).thenReturn(100_000L);
        when(records.totalApprovedUntil(DAY)).thenReturn(150_000L);
        when(records.totalRefundedUntil(DAY)).thenReturn(20_000L);
    }

    @Test
    void PG_내역과_같으면_일치() {
        when(mapper.pgNetOn(DAY)).thenReturn(30_000L);

        service.run(DAY);

        verifySaved(100_000, 130_000, 130_000, true);
        verify(operationLog, never()).review(any(), any(), any(), any());
    }

    @Test
    void PG에_환불이_빠져_있으면_수동_확인_큐에_올린다() {
        when(mapper.pgNetOn(DAY)).thenReturn(50_000L);

        service.run(DAY);

        verifySaved(100_000, 130_000, 150_000, false);
        verify(operationLog).review(eq("BALANCE_MISMATCH"), any(), any(), any());
    }

    @Test
    void 전날부터_이어진_차이는_불일치로_남기되_다시_올리지_않는다() {
        when(mapper.findDailyBalance(PREV)).thenReturn(new DailyBalance(1L, PREV, 0L, 0L, 0L, 0L, 0L, 0L,
                100_000L, 99_000L, false, null));
        when(mapper.pgNetOn(DAY)).thenReturn(30_000L);

        service.run(DAY);

        verifySaved(100_000, 130_000, 129_000, false);
        verify(operationLog, never()).review(any(), any(), any(), any());
    }

    private void verifySaved(long prev, long expected, long actual, boolean matched) {
        verify(mapper).upsertDailyBalance(eq(DAY), eq(prev), anyLong(), anyLong(), anyLong(), anyLong(), anyLong(),
                eq(expected), eq(actual), eq(matched));
    }
}
