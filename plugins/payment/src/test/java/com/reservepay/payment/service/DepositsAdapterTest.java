package com.reservepay.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.reservepay.contracts.Deposits.Deposit;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.Capability;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.mapper.RefundMapper;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DepositsAdapterTest {

    private final PgRouter router = mock(PgRouter.class);
    private final DepositsAdapter deposits = new DepositsAdapter(mock(PaymentMapper.class), mock(RefundMapper.class),
            mock(RefundService.class), router);
    private final PgClient full = mock(PgClient.class);
    private final PgClient basic = mock(PgClient.class);

    @BeforeEach
    void setUp() {
        when(full.channel()).thenReturn("FULL");
        when(basic.channel()).thenReturn("BASIC");
        when(router.forNewPayment(any())).thenReturn(basic);
        when(router.findAvailable(argThat(c -> c != null && c.contains(Capability.INSTALLMENT))))
                .thenReturn(Optional.of(full));
    }

    @Test
    void 오만원부터_6개월까지_할부를_허용한다() {
        Deposit deposit = deposits.create(1L, "CARD", 50_000);
        assertEquals(6, deposit.maxInstallmentMonths());
        assertEquals("FULL", deposit.pgChannel());
    }

    @Test
    void 오만원_미만이거나_간편결제이면_일시불만() {
        assertEquals(0, deposits.create(1L, "CARD", 49_999).maxInstallmentMonths());
        assertEquals(0, deposits.create(1L, "EASY_PAY", 50_000).maxInstallmentMonths());
    }

    @Test
    void 할부가_되는_채널이_없으면_일시불로_받는다() {
        when(router.findAvailable(any())).thenReturn(Optional.empty());
        Deposit deposit = deposits.create(1L, "CARD", 50_000);
        assertEquals(0, deposit.maxInstallmentMonths());
        assertEquals("BASIC", deposit.pgChannel());
    }
}
