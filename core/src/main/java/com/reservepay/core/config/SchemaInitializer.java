package com.reservepay.core.config;

import com.reservepay.core.plugin.Plugin;
import java.util.Comparator;
import java.util.List;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

/** 조립된 플러그인의 테이블을 순서대로 만든다. 다시 실행해도 안전한 문장만 schema 파일에 둔다 */
@Component
public class SchemaInitializer implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(SchemaInitializer.class);

    private final DataSource dataSource;
    private final List<Plugin> plugins;

    public SchemaInitializer(DataSource dataSource, List<Plugin> plugins) {
        this.dataSource = dataSource;
        this.plugins = plugins.stream().sorted(Comparator.comparingInt(Plugin::order)).toList();
    }

    @Override
    public void afterPropertiesSet() {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        populator.setSqlScriptEncoding("UTF-8");
        for (Plugin plugin : plugins) {
            ClassPathResource schema = new ClassPathResource("schema/" + plugin.id() + ".sql");
            if (schema.exists()) {
                populator.addScript(schema);
            }
        }
        DatabasePopulatorUtils.execute(populator, dataSource);
        log.info("plugins: {}", plugins.stream().map(Plugin::id).toList());
    }
}
