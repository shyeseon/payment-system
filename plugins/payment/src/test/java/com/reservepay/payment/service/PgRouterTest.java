package com.reservepay.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.reservepay.core.exception.ApiException;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.Capability;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.contracts.pg.PgClient.PgStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PgRouterTest {

    private static final Set<Capability> CARD = Set.of(Capability.CARD, Capability.PARTIAL_CANCEL);
    private static final Set<Capability> FULL = Set.of(Capability.values());

    private final MutableClock clock = new MutableClock();
    private final PgRouter router = new PgRouter(List.of(new StubPg("MAIN", FULL), new StubPg("SUB", CARD)),
            List.of("MAIN", "SUB"), clock);

    @Test
    void 정상이면_우선순위가_가장_높은_채널을_고른다() {
        assertEquals("MAIN", router.forNewPayment(CARD).channel());
    }

    @Test
    void 연속_5회_실패하면_새_결제만_보조_채널로_우회하고_30초_뒤_복귀한다() {
        fail("MAIN", 4);
        assertEquals("MAIN", router.forNewPayment(CARD).channel());
        fail("MAIN", 1);
        assertEquals("SUB", router.forNewPayment(CARD).channel());
        assertEquals("MAIN", router.get("MAIN").channel()); // 기존 결제는 원래 채널로

        clock.now = clock.now.plusSeconds(31);
        assertEquals("MAIN", router.forNewPayment(CARD).channel());
        fail("MAIN", 1); // 복귀 직후 실패하면 바로 다시 차단
        assertEquals("SUB", router.forNewPayment(CARD).channel());
    }

    @Test
    void 차단이_풀린_뒤에는_시험_호출_3건만_보내고_모두_성공해야_완전히_연다() {
        fail("MAIN", 5);
        clock.now = clock.now.plusSeconds(30);
        for (int i = 0; i < 3; i++) {
            assertEquals("MAIN", router.forNewPayment(CARD).channel());
        }
        assertEquals("SUB", router.forNewPayment(CARD).channel()); // 시험 결과가 나올 때까지 나머지는 보조 채널로
        assertEquals(List.of("SUB"), router.open().stream().map(PgClient::channel).toList());
        for (int i = 0; i < 3; i++) {
            router.call("MAIN", pg -> PgResult.of(PgStatus.APPROVED, null));
        }
        for (int i = 0; i < 5; i++) {
            assertEquals("MAIN", router.forNewPayment(CARD).channel());
        }
    }

    @Test
    void 업무_거절은_장애로_세지_않고_실패_횟수를_초기화한다() {
        fail("MAIN", 4);
        router.call("MAIN", pg -> PgResult.failed("REJECT_CARD_COMPANY"));
        fail("MAIN", 4);
        assertEquals("MAIN", router.forNewPayment(CARD).channel());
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
        assertThrows(ApiException.class, () -> router.forNewPayment(CARD));
    }

    @Test
    void 구현체가_없는_채널을_설정하면_기동하지_않는다() {
        assertThrows(IllegalStateException.class,
                () -> new PgRouter(List.of(new StubPg("MAIN", FULL)), List.of("TOSS"), clock));
    }

    @Test
    void 필요한_기능을_지원하는_채널만_고른다() {
        fail("MAIN", 5); // SUB만 남았고 SUB는 할부와 카드 등록을 지원하지 않음
        assertTrue(router.findAvailable(Set.of(Capability.CARD, Capability.INSTALLMENT)).isEmpty());
        assertEquals("SUB", router.forNewPayment(CARD).channel());
        ApiException blocked = assertThrows(ApiException.class, () -> router.forNewPayment(Set.of(Capability.BILLING)));
        assertEquals("PAY-3009", blocked.errorCode.code()); // 지원하는 채널이 잠시 막힘
        PgRouter cardOnly = new PgRouter(List.of(new StubPg("SUB", CARD)), List.of("SUB"), clock);
        ApiException none = assertThrows(ApiException.class, () -> cardOnly.forNewPayment(Set.of(Capability.BILLING)));
        assertEquals("PAY-3011", none.errorCode.code()); // 지원하는 채널이 없음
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

    private record StubPg(String channel, Set<Capability> capabilities) implements PgClient {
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
