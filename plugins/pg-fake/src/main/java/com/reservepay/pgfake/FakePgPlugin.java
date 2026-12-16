package com.reservepay.pgfake;

import com.reservepay.core.plugin.Plugin;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 테스트용 가짜 PG. 외부 시스템 흉내라 자기 장부 테이블을 따로 가진다 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.pgfake.mapper")
public class FakePgPlugin implements Plugin {

    @Override
    public String id() {
        return "pg-fake";
    }

    @Override
    public int order() {
        return 50;
    }
}
