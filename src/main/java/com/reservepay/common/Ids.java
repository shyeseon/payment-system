package com.reservepay.common;

import java.util.UUID;

public final class Ids {
    private Ids() {}

    /** 결제 ID: UUID에서 하이픈을 뺀 32자 — 설계서 6.6 */
    public static String newPaymentKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
