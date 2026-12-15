package com.reservepay.point;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 포인트: 보유/예약 중 분리, 예약 → 확정/해제 — 설계서 5.4.
 * 잔액 변경은 전부 조건부 UPDATE라 동시 요청에도 음수가 되지 않는다.
 */
@Service
public class PointService {

    private final PointMapper pointMapper;

    public PointService(PointMapper pointMapper) {
        this.pointMapper = pointMapper;
    }

    public void reserve(Long memberId, long amount) {
        if (amount > 0 && pointMapper.reserve(memberId, amount) == 0) {
            throw new ApiException(ErrorCode.PAY_3007);
        }
    }

    public void release(Long memberId, long amount) {
        if (amount > 0) {
            pointMapper.release(memberId, amount);
        }
    }

    public void confirmUse(Long memberId, long amount, Long refId) {
        if (amount > 0 && pointMapper.confirmUse(memberId, amount) > 0) {
            pointMapper.insertLedger(memberId, "USE", amount, "AUTO_PAY", refId);
        }
    }

    public void earn(Long memberId, long amount, Long refId) {
        if (amount > 0) {
            pointMapper.add(memberId, amount);
            pointMapper.insertLedger(memberId, "EARN", amount, "AUTO_PAY", refId);
        }
    }

    public void restore(Long memberId, long amount, Long refId) {
        if (amount > 0) {
            pointMapper.add(memberId, amount);
            pointMapper.insertLedger(memberId, "RESTORE", amount, "AUTO_PAY", refId);
        }
    }

    /** 적립 회수(환불 시). 이미 써 버렸으면 회수하지 않는다 */
    public boolean revertEarn(Long memberId, long amount, Long refId) {
        if (amount <= 0 || pointMapper.deduct(memberId, amount) == 0) {
            return false;
        }
        pointMapper.insertLedger(memberId, "EARN_REVERT", amount, "AUTO_PAY", refId);
        return true;
    }

    public Map<String, Object> view(Long memberId) {
        PointMapper.Balance balance = pointMapper.find(memberId);
        long held = balance == null ? 0 : balance.balance();
        long reserved = balance == null ? 0 : balance.reserved();
        return Map.of("balance", held, "reserved", reserved, "available", held - reserved,
                "ledger", pointMapper.findLedger(memberId));
    }
}
