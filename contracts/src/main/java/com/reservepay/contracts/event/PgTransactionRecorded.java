package com.reservepay.contracts.event;

import com.reservepay.contracts.pg.PgClient.PgTransaction;
import java.time.LocalDate;

/** PG 쪽에서 거래가 생김. 거래 조회 API가 없는 PG가 대사 자료를 넘길 때 사용 */
public record PgTransactionRecorded(String channel, PgTransaction transaction, LocalDate date) {}
