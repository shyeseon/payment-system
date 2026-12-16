package com.reservepay.core.config;

import com.reservepay.core.plugin.Plugin;
import com.reservepay.core.security.AuthInterceptor;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final List<Plugin> plugins;

    public WebConfig(List<Plugin> plugins) {
        this.plugins = plugins;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 같은 주소에 서로 다른 권한을 정한 플러그인이 있으면 기동을 멈춘다
        Map<String, String> requiredRoles = plugins.stream().flatMap(p -> p.requiredRoles().entrySet().stream())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        registry.addInterceptor(new AuthInterceptor(requiredRoles))
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns(plugins.stream().flatMap(p -> p.publicPaths().stream()).toList());
    }
}
