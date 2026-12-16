package com.reservepay.point.service;

import com.reservepay.contracts.Points;
import com.reservepay.contracts.SharedErrors;
import com.reservepay.core.common.Money;
import com.reservepay.core.exception.ApiException;
import com.reservepay.point.dto.PointEntryResponse;
import com.reservepay.point.mapper.PointMapper;
import com.reservepay.point.model.PointBalance;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 포인트: 보유/예약 중 분리, 예약 → 확정/해제 — 명세 5.4.
 * 잔액 변경은 전부 조건부 UPDATE라 동시 요청에도 음수가 되지 않는다.
 */
@Service
public class PointService implements Points {

    private static final int EARN_BPS = 100; // 적립: 결제 금액의 1% — 미정(20.1), 권장값

    private final PointMapper pointMapper;

    public PointService(PointMapper pointMapper) {
        this.pointMapper = pointMapper;
    }

    @Override
    public void reserve(Long memberId, long amount) {
        if (amount > 0 && pointMapper.reserve(memberId, amount) == 0) {
            throw new ApiException(SharedErrors.PAY_3007);
        }
    }

    @Override
    public void release(Long memberId, long amount) {
        if (amount > 0) {
            pointMapper.release(memberId, amount);
        }
    }

    @Override
    public void confirmUse(Long memberId, long amount, Long refId) {
        if (amount > 0 && pointMapper.confirmUse(memberId, amount) > 0) {
            pointMapper.insertLedger(memberId, "USE", amount, "AUTO_PAY", refId);
        }
    }

    @Override
    public void earn(Long memberId, long paidAmount, Long refId) {
        long amount = Money.rate(paidAmount, EARN_BPS);
        if (amount > 0) {
            pointMapper.add(memberId, amount);
            pointMapper.insertLedger(memberId, "EARN", amount, "AUTO_PAY", refId);
        }
    }

    @Override
    public void restore(Long memberId, long amount, Long refId) {
        if (amount > 0) {
            pointMapper.add(memberId, amount);
            pointMapper.insertLedger(memberId, "RESTORE", amount, "AUTO_PAY", refId);
        }
    }

    /** 적립 회수(환불 시). 적립률이 바뀌어도 맞도록 적립 내역의 금액을 쓴다. 이미 써 버렸으면 회수하지 않는다 */
    @Override
    public boolean revertEarn(Long memberId, Long refId) {
        long amount = pointMapper.findEarned(memberId, "AUTO_PAY", refId);
        if (amount == 0) {
            return true; // 적립한 것이 없으면 회수할 것도 없다
        }
        if (pointMapper.deduct(memberId, amount) == 0) {
            return false;
        }
        pointMapper.insertLedger(memberId, "EARN_REVERT", amount, "AUTO_PAY", refId);
        return true;
    }

    /** 포인트 사용분은 보관 금액 충당으로 잡는다 (16.5 확장) */
    @Override
    public long usedUntil(LocalDate date) {
        return pointMapper.pointInUntil(date);
    }

    public Map<String, Object> view(Long memberId) {
        PointBalance balance = pointMapper.find(memberId);
        long held = balance == null ? 0 : balance.balance();
        long reserved = balance == null ? 0 : balance.reserved();
        return Map.of("balance", held, "reserved", reserved, "available", held - reserved,
                "ledger", pointMapper.findLedger(memberId).stream().map(PointEntryResponse::from).toList());
    }
}
