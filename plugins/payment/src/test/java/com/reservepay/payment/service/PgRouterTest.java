package com.reservepay.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.reservepay.core.exception.ApiException;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.contracts.pg.PgClient.PgStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class PgRouterTest {

    private final MutableClock clock = new MutableClock();
    private final PgRouter router = new PgRouter(List.of(new StubPg("MAIN"), new StubPg("SUB")),
            List.of("MAIN", "SUB"), clock);

    @Test
    void 정상이면_우선순위가_가장_높은_채널을_고른다() {
        assertEquals("MAIN", router.forNewPayment().channel());
    }

    @Test
    void 연속_5회_실패하면_새_결제만_보조_채널로_우회하고_30초_뒤_복귀한다() {
        fail("MAIN", 4);
        assertEquals("MAIN", router.forNewPayment().channel());
        fail("MAIN", 1);
        assertEquals("SUB", router.forNewPayment().channel());
        assertEquals("MAIN", router.get("MAIN").channel()); // 기존 결제는 원래 채널로

        clock.now = clock.now.plusSeconds(31);
        assertEquals("MAIN", router.forNewPayment().channel());
        fail("MAIN", 1); // 복귀 직후 실패하면 바로 다시 차단
        assertEquals("SUB", router.forNewPayment().channel());
    }

    @Test
    void 업무_거절은_장애로_세지_않고_실패_횟수를_초기화한다() {
        fail("MAIN", 4);
        router.call("MAIN", pg -> PgResult.failed("REJECT_CARD_COMPANY"));
        fail("MAIN", 4);
        assertEquals("MAIN", router.forNewPayment().channel());
    }

    @Test
    void 예외는_확인_중으로_바꾼다() {
        PgResult result = router.call("MAIN", pg -> {
            throw new IllegalStateException("timeout");
        });
        assertEquals(PgStatus.UNKNOWN, result.status());
    }

    @Test
    void 모든_채널이_막히면_새_결제를_거절한다() {
        fail("MAIN", 5);
        fail("SUB", 5);
        assertThrows(ApiException.class, router::forNewPayment);
    }

    @Test
    void 구현체가_없는_채널을_설정하면_기동하지_않는다() {
        assertThrows(IllegalStateException.class,
                () -> new PgRouter(List.of(new StubPg("MAIN")), List.of("TOSS"), clock));
    }

    private void fail(String channel, int times) {
        for (int i = 0; i < times; i++) {
            router.call(channel, pg -> PgResult.unknown("HTTP_500"));
        }
    }

    private static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-16T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private record StubPg(String channel) implements PgClient {
        @Override
        public boolean requiresPgPaymentKey() {
            return false;
        }

        @Override
        public PgResult confirm(PgRef ref, long amount) {
            return null;
        }

        @Override
        public PgResult getPayment(PgRef ref) {
            return null;
        }

        @Override
        public PgResult cancel(PgRef ref, long cancelAmount, long remaining, String reason, String idempotencyKey) {
            return null;
        }

        @Override
        public IssuedBillingKey issueBillingKey(String authKey, String customerKey) {
            return null;
        }

        @Override
        public PgResult chargeBillingKey(String billingKey, String customerKey, PgRef ref, long amount, String name) {
            return null;
        }
    }
}
