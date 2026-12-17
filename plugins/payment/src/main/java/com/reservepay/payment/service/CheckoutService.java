package com.reservepay.payment.service;

import com.reservepay.contracts.Members;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import java.util.Map;
import java.util.Set;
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

    /** channel: 주문을 만들 때 정해진 채널. 없으면 카드 등록에 쓸 채널을 고른다 */
    public Map<String, Object> config(Long memberId, String channel) {
        PgClient pg = channel == null ? pgRouter.forNewPayment(Set.of(PgClient.Capability.BILLING))
                : pgRouter.all().stream().filter(c -> c.channel().equals(channel)).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.COM_0004));
        return Map.of("channel", pg.channel(), "clientKey", pg.clientKey(),
                "customerKey", members.customerKey(memberId));
    }
}
