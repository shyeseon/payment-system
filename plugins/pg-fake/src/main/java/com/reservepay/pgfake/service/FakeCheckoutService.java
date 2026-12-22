package com.reservepay.pgfake.service;

import com.reservepay.contracts.event.DemoCardIssued;
import com.reservepay.contracts.event.DemoMembersCreated;
import com.reservepay.pgfake.mapper.FakePgMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/** 고객이 PG 화면에서 하는 행동을 흉내 낸다: 결제 인증, 카드 등록 */
@Service
@ConditionalOnExpression("'${reservepay.pg.channels}'.contains('FAKE_')")
public class FakeCheckoutService {

    private final FakePgMapper fakePgMapper;
    private final ApplicationEventPublisher events;

    private final String demoChannel;

    public FakeCheckoutService(FakePgMapper fakePgMapper, ApplicationEventPublisher events,
                               @Value("${reservepay.pg.channels}") List<String> channels) {
        this.fakePgMapper = fakePgMapper;
        this.events = events;
        this.demoChannel = channels.stream().map(String::trim).filter(c -> c.startsWith("FAKE_")).findFirst().orElseThrow();
    }

    /** channel: 주문을 만들 때 받은 채널. 가짜 PG의 장부에 남길 뿐이라 없으면 첫 채널로 적는다 */
    public Map<String, Object> checkout(String channel, String paymentKey, long amount, String simulate,
                                        int installmentMonths) {
        if ("FAIL".equals(simulate)) {
            return Map.of("status", "FAILED", "message", "카드사 거절 (시뮬레이션)");
        }
        String pgTxId = FakePgClient.newTxId();
        fakePgMapper.authenticate(channel == null ? demoChannel : channel, pgTxId, paymentKey, amount, installmentMonths);
        return Map.of("status", "IN_PROGRESS", "pgTxId", pgTxId);
    }

    /**
     * 빌링키 발급 — 명세 5.2. 카드정보는 PG(여기)에서 끝나고 우리 서버는 돌려받은 빌링키만 등록한다.
     * simulate=DECLINE이면 청구가 항상 거절되는 카드
     */
    public Map<String, Object> issueBillingKey(String cardLabel, String simulate) {
        String billingKey = "FAKEBK" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        fakePgMapper.insertBillingKey(billingKey, cardLabel, "DECLINE".equals(simulate));
        return Map.of("status", "ISSUED", "billingKey", billingKey, "cardLabel", cardLabel);
    }

    /** 실제 PG의 카드는 카드 등록창에서만 등록할 수 있어 가짜 PG를 켰을 때만 데모 카드를 만든다 */
    @EventListener
    public void seedDemoCard(DemoMembersCreated event) {
        String billingKey = "FAKEBKSEED" + event.customerId();
        fakePgMapper.insertBillingKey(billingKey, "데모카드 1234", false);
        events.publishEvent(new DemoCardIssued(event.customerId(), demoChannel, billingKey, "데모카드 1234"));
    }
}
