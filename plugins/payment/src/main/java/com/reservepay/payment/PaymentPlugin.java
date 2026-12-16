package com.reservepay.payment;

import com.reservepay.core.plugin.Plugin;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 결제: 예약금 승인과 환불, 등록 카드 청구, PG 라우팅, 웹훅 처리 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.payment.mapper")
public class PaymentPlugin implements Plugin {

    @Override
    public String id() {
        return "payment";
    }

    @Override
    public int order() {
        return 30;
    }
}
