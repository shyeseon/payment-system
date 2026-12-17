package com.reservepay.settlement.model;

import java.util.List;

/** 정산서: 지급 한 건과 거기에 묶인 원장. 지급이 끝난 원장은 바뀌지 않으므로 파일로 보관하지 않고 요청할 때 만든다 */
public record Statement(Payout payout, String restaurantName, List<Ledger> ledgers) {

    public String number() {
        return "ST-" + payout.payoutDate().toString().replace("-", "") + "-" + payout.id();
    }

    public long grossTotal() {
        return ledgers.stream().mapToLong(Ledger::grossAmount).sum();
    }

    public long feeTotal() {
        return ledgers.stream().mapToLong(Ledger::feeAmount).sum();
    }
}
