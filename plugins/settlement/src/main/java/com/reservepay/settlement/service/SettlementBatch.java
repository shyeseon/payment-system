package com.reservepay.settlement.service;

import com.reservepay.core.common.Kst;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 대사, 지급, 잔액 대사는 배치 — 명세 6.8. 운영자 화면에서 수동 실행도 가능 */
@Component
public class SettlementBatch {

    private final ReconService reconService;
    private final SettlementService settlementService;
    private final BalanceService balanceService;

    public SettlementBatch(ReconService reconService, SettlementService settlementService,
                           BalanceService balanceService) {
        this.reconService = reconService;
        this.settlementService = settlementService;
        this.balanceService = balanceService;
    }

    /** 전일 대사 */
    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Seoul")
    public void dailyRecon() {
        reconService.run(Kst.today().minusDays(1));
    }

    /** 당일 지급 실행 (기준일 2영업일 경과분) */
    @Scheduled(cron = "0 0 6 * * *", zone = "Asia/Seoul")
    public void dailyPayout() {
        settlementService.runPayout(Kst.today());
    }

    /** 전일 보관 금액 잔액 대사 */
    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul")
    public void dailyBalance() {
        balanceService.run(Kst.today().minusDays(1));
    }
}
