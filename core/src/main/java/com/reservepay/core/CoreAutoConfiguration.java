package com.reservepay.core;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 커널: 플러그인 조립, 테이블 생성 실행, 공통 예외, 로그인·권한 검사. 업무 기능과 테이블은 두지 않는다 */
@AutoConfiguration
@EnableScheduling
@ComponentScan
public class CoreAutoConfiguration {}
