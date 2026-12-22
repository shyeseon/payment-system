package com.reservepay.operation;

import com.reservepay.core.plugin.Plugin;
import java.util.List;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 운영: 거래 이력, 감사, 수동 확인 큐, 기능 상태, 지표, 경보 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.operation.mapper")
public class OperationPlugin implements Plugin {

    @Override
    public String id() {
        return "operation";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public List<String> publicPaths() {
        return List.of("/api/v1/status"); // 기능 상태 (9.6)
    }
}
