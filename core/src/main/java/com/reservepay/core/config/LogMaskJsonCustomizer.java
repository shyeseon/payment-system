package com.reservepay.core.config;

import com.reservepay.core.common.Mask;
import org.springframework.boot.json.JsonWriter.Members;
import org.springframework.boot.json.JsonWriter.ValueProcessor;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/** JSON 로그의 모든 글자 값에 가림 규칙을 건다. application.yml의 logging.structured.json.customizer로 지정 */
public class LogMaskJsonCustomizer implements StructuredLoggingJsonMembersCustomizer<Object> {

    @Override
    public void customize(Members<Object> members) {
        members.applyingValueProcessor(ValueProcessor.of(String.class, Mask::text));
    }
}
