package com.reservepay.pgtoss.service;

import com.reservepay.contracts.WebOrigins;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * 결제창이 쓰는 출처 — 명세 13.6. 데스크톱 결제창은 아이프레임으로 열려 프레임 출처도 허용해야 한다.
 * 실제 키로 결제창을 띄워 확인한 목록이 아니다. 보고 전용으로 돌려 위반 보고가 없는지 본 뒤 강제로 바꾼다
 */
@Component
@ConditionalOnExpression("'${reservepay.pg.channels}'.contains('TOSS')")
public class TossWebOrigins implements WebOrigins {

    private static final String ALL = "https://*.tosspayments.com";

    @Override
    public List<String> scripts() {
        return List.of("https://js.tosspayments.com");
    }

    @Override
    public List<String> frames() {
        return List.of(ALL);
    }

    @Override
    public List<String> connects() {
        return List.of(ALL);
    }
}
