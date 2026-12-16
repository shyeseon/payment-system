package com.reservepay.reservation;

import com.reservepay.core.plugin.Plugin;
import java.util.List;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 예약: 식당, 좌석, 주문, 방문·노쇼 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.reservation.mapper")
public class ReservationPlugin implements Plugin {

    @Override
    public String id() {
        return "reservation";
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public List<String> publicPaths() {
        return List.of("/api/v1/restaurants/**"); // 조회 공개
    }
}
