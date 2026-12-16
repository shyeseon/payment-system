package com.reservepay.point.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.reservepay.point.mapper.PointMapper;
import org.junit.jupiter.api.Test;

class PointServiceTest {

    private final PointMapper mapper = mock(PointMapper.class);
    private final PointService service = new PointService(mapper);

    @Test
    void 결제_금액의_1퍼센트를_적립한다() {
        service.earn(1L, 30_000, 7L);

        verify(mapper).add(1L, 300);
        verify(mapper).insertLedger(1L, "EARN", 300, "AUTO_PAY", 7L);
    }

    @Test
    void 회수는_현재_적립률이_아니라_적립했던_금액으로_한다() {
        when(mapper.findEarned(1L, "AUTO_PAY", 7L)).thenReturn(600L); // 적립률이 2%였을 때의 30,000원 결제
        when(mapper.deduct(1L, 600)).thenReturn(1);

        assertTrue(service.revertEarn(1L, 7L));
        verify(mapper).insertLedger(1L, "EARN_REVERT", 600, "AUTO_PAY", 7L);
    }

    @Test
    void 이미_써_버린_적립은_회수하지_않는다() {
        when(mapper.findEarned(1L, "AUTO_PAY", 7L)).thenReturn(300L);
        when(mapper.deduct(1L, 300)).thenReturn(0);

        assertFalse(service.revertEarn(1L, 7L));
        verify(mapper, never()).insertLedger(any(), any(), anyLong(), any(), any());
    }

    @Test
    void 적립한_적이_없으면_회수할_것이_없다() {
        assertTrue(service.revertEarn(1L, 7L));
        verify(mapper, never()).deduct(any(), anyLong());
    }
}
