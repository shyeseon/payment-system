package com.reservepay.contracts;

import com.reservepay.core.exception.ApiException;
import java.time.LocalDate;

/** 포인트 플러그인이 제공. 예약 → 확정 또는 해제. 플러그인이 없으면 {@link #NONE} */
public interface Points {

    void reserve(Long memberId, long amount);

    void release(Long memberId, long amount);

    void confirmUse(Long memberId, long amount, Long refId);

    /** 결제 금액을 넘기면 적립할 포인트는 포인트 플러그인이 정한다. 결제 완료와 같은 트랜잭션에서 부른다 */
    void earn(Long memberId, long paidAmount, Long refId);

    void restore(Long memberId, long amount, Long refId);

    /** 그 결제로 실제 적립한 만큼 회수. 이미 써 버려 회수하지 못하면 false */
    boolean revertEarn(Long memberId, Long refId);

    /** 그날까지 사용한 포인트의 합 (복구분 제외) */
    long usedUntil(LocalDate date);

    Points NONE = new Points() {
        @Override
        public void reserve(Long memberId, long amount) {
            if (amount > 0) {
                throw new ApiException(SharedErrors.PAY_3007);
            }
        }

        @Override
        public void release(Long memberId, long amount) {}

        @Override
        public void confirmUse(Long memberId, long amount, Long refId) {}

        @Override
        public void earn(Long memberId, long paidAmount, Long refId) {}

        @Override
        public void restore(Long memberId, long amount, Long refId) {}

        @Override
        public boolean revertEarn(Long memberId, Long refId) {
            return true;
        }

        @Override
        public long usedUntil(LocalDate date) {
            return 0;
        }
    };
}
