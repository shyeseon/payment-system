package com.reservepay.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 조립만 한다. 플러그인은 각자의 자동 구성으로 등록된다 */
@SpringBootApplication
public class ReservepayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReservepayApplication.class, args);
    }
}
