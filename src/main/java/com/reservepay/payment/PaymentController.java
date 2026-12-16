package com.reservepay.payment;

import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import com.reservepay.member.MemberMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 결제창·카드 등록창을 여는 데 필요한 값. 클라이언트 키는 공개용이고 시크릿 키는 내려주지 않는다 */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PgRouter pgRouter;
    private final MemberMapper memberMapper;
    private final String tossClientKey;

    public PaymentController(PgRouter pgRouter, MemberMapper memberMapper,
                             @Value("${reservepay.toss.client-key}") String tossClientKey) {
        this.pgRouter = pgRouter;
        this.memberMapper = memberMapper;
        this.tossClientKey = tossClientKey;
    }

    @GetMapping("/checkout-config")
    public Map<String, Object> checkoutConfig(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return Map.of("channel", pgRouter.forNewPayment().channel(), "clientKey", tossClientKey,
                "customerKey", memberMapper.findCustomerKey(member.id()));
    }
}
