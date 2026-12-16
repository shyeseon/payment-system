package com.reservepay.settlement;

import com.reservepay.core.plugin.Plugin;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 정산: 원장, 대사, 지급, 잔액 확인 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.settlement.mapper")
public class SettlementPlugin implements Plugin {

    @Override
    public String id() {
        return "settlement";
    }

    @Override
    public int order() {
        return 40;
    }
}
