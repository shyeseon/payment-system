package com.reservepay.payment.service;

import com.reservepay.contracts.Members;
import com.reservepay.contracts.pg.PgClient;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 결제창·카드 등록창을 여는 데 필요한 값. 시크릿 키는 내려주지 않는다 */
@Service
public class CheckoutService {

    private final PgRouter pgRouter;
    private final Members members;

    public CheckoutService(PgRouter pgRouter, Members members) {
        this.pgRouter = pgRouter;
        this.members = members;
    }

    public Map<String, Object> config(Long memberId) {
        PgClient pg = pgRouter.forNewPayment();
        return Map.of("channel", pg.channel(), "clientKey", pg.clientKey(),
                "customerKey", members.customerKey(memberId));
    }
}
