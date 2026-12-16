package com.reservepay.point;

import com.reservepay.core.plugin.Plugin;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 포인트: 적립, 예약, 사용, 복구 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.point.mapper")
public class PointPlugin implements Plugin {

    @Override
    public String id() {
        return "point";
    }

    @Override
    public int order() {
        return 40;
    }
}
