package com.reservepay.autopay;

import com.reservepay.core.plugin.Plugin;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;

/** 매장 자동결제: 카드 등록, 승인 요청, 청구 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.autopay.mapper")
public class AutoPayPlugin implements Plugin {

    @Override
    public String id() {
        return "autopay";
    }

    @Override
    public int order() {
        return 40;
    }

    /** 빌링키 암호화(AES-GCM) — 명세 5.2, 13.8. 키는 환경변수로 주입, 기본값은 로컬 데모용 */
    @Bean
    public TextEncryptor textEncryptor(@Value("${reservepay.crypto.password}") String password,
                                       @Value("${reservepay.crypto.salt}") String saltHex) {
        return Encryptors.delux(password, saltHex);
    }
}
