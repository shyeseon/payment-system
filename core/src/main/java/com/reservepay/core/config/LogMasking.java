package com.reservepay.core.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.CoreConstants;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.pattern.DynamicConverter;
import com.reservepay.core.common.Mask;
import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;
import org.springframework.stereotype.Component;

/**
 * 글자로 찍는 로그(콘솔 등)의 문장과 예외 내용에 가림 규칙을 건다 (설계서 15장).
 * JSON 파일 로그는 LogMaskJsonCustomizer가 맡는다.
 * 기동 초기에 Spring이 찍는 몇 줄은 이 설정보다 먼저 나간다.
 */
@Component
public class LogMasking {

    @PostConstruct
    @SuppressWarnings("unchecked")
    void install() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            return;
        }
        Map<String, Supplier<DynamicConverter>> rules =
                (Map<String, Supplier<DynamicConverter>>) context.getObject(CoreConstants.PATTERN_RULE_REGISTRY_FOR_SUPPLIERS);
        if (rules == null) {
            rules = new HashMap<>();
            context.putObject(CoreConstants.PATTERN_RULE_REGISTRY_FOR_SUPPLIERS, rules);
        }
        for (String word : new String[] {"m", "msg", "message"}) {
            rules.put(word, MaskedMessage::new);
        }
        rules.put("wEx", MaskedThrowable::new);

        // 이미 만들어진 출력기는 새 규칙으로 다시 시작해야 반영된다
        Iterator<Appender<ILoggingEvent>> appenders = context.getLogger(Logger.ROOT_LOGGER_NAME).iteratorForAppenders();
        while (appenders.hasNext()) {
            if (appenders.next() instanceof OutputStreamAppender<ILoggingEvent> appender
                    && appender.getEncoder() instanceof PatternLayoutEncoder encoder) {
                encoder.stop();
                encoder.start();
            }
        }
    }

    public static class MaskedMessage extends MessageConverter {
        @Override
        public String convert(ILoggingEvent event) {
            return Mask.text(super.convert(event));
        }
    }

    public static class MaskedThrowable extends ExtendedWhitespaceThrowableProxyConverter {
        @Override
        public String convert(ILoggingEvent event) {
            return Mask.text(super.convert(event));
        }
    }
}
