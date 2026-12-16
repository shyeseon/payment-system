package com.reservepay.point.mapper;

import com.reservepay.point.model.PointBalance;
import com.reservepay.point.model.PointEntry;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PointMapper {

    PointBalance find(Long memberId);

    /** 예약: 사용 가능(보유 − 예약 중) 안에서만, 조건부 UPDATE — 명세 5.4 */
    int reserve(@Param("memberId") Long memberId, @Param("amount") long amount);

    /** 예약 해제 (카드 청구 실패 보상) */
    int release(@Param("memberId") Long memberId, @Param("amount") long amount);

    /** 확정: 예약분을 실제 차감 */
    int confirmUse(@Param("memberId") Long memberId, @Param("amount") long amount);

    void add(@Param("memberId") Long memberId, @Param("amount") long amount);

    /** 적립 회수: 이미 써 버렸으면 0행 (회수 불가) */
    int deduct(@Param("memberId") Long memberId, @Param("amount") long amount);

    void insertLedger(@Param("memberId") Long memberId, @Param("kind") String kind, @Param("amount") long amount,
                      @Param("refType") String refType, @Param("refId") Long refId);

    /** 한 결제로 적립한 포인트. 없으면 0 */
    long findEarned(@Param("memberId") Long memberId, @Param("refType") String refType, @Param("refId") Long refId);

    List<PointEntry> findLedger(Long memberId);

    // ---- 잔액 대사용 집계: 포인트 사용분은 보관 금액 충당으로 잡는다 (16.5 확장) ----

    long pointInUntil(LocalDate date);
}
