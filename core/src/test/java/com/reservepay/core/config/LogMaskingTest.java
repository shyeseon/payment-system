package com.reservepay.core.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class LogMaskingTest {

    @Test
    void 이미_만들어진_출력기에도_문장과_예외_내용이_가려진다() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%m%n%wEx");
        encoder.start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        OutputStreamAppender<ILoggingEvent> appender = new OutputStreamAppender<>();
        appender.setContext(context);
        appender.setEncoder(encoder);
        appender.setOutputStream(out);
        appender.start();
        root.addAppender(appender);
        try {
            new LogMasking().install();
            Logger logger = context.getLogger("mask-test");
            appender.doAppend(new LoggingEvent("x", logger, Level.ERROR, "login password={} phone={}",
                    new IllegalStateException("bad token=abcdefghijklmnop for 010-1234-5678"),
                    new Object[] {"secret123!", "01012345678"}));
        } finally {
            root.detachAppender(appender);
        }
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("password=****"), text);
        assertTrue(text.contains("010-****-5678"), text);
        assertTrue(text.contains("token=abcdef****"), text);
        assertTrue(text.contains("IllegalStateException"), text);
        assertFalse(text.contains("secret123") || text.contains("ghijklmnop") || text.contains("1234-5678"), text);
    }
}
