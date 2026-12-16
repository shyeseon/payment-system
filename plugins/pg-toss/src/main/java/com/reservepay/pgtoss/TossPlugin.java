package com.reservepay.pgtoss;

import com.reservepay.core.plugin.Plugin;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 토스페이먼츠 연동 */
@AutoConfiguration
@ComponentScan
public class TossPlugin implements Plugin {

    @Override
    public String id() {
        return "pg-toss";
    }

    @Override
    public int order() {
        return 50;
    }

    @Override
    public List<String> publicPaths() {
        return List.of("/api/v1/webhooks/**");
    }
}
