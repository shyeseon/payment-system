package com.reservepay.contracts;

import java.util.Collection;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * 시간대별 남은 좌석 카운터 — 명세 7장 2단계. Redis 플러그인이 제공하고, 없거나 장애면 {@link #NONE}처럼 동작한다.
 * DB에 가기 전에 먼저 거르는 용도다. 좌석의 최종 판정은 항상 DB의 조건부 UPDATE가 한다
 */
public interface SeatCounter {

    /** UNAVAILABLE: 카운터를 쓸 수 없음. DB로 바로 간다 */
    enum Hold { HELD, FULL, UNAVAILABLE }

    /** 좌석을 먼저 잡는다. 카운터가 비어 있으면 remainingInDb로 채운다. 음수를 주면 채우지 않는다 */
    Hold tryHold(long slotId, int count, IntSupplier remainingInDb);

    /** 잡았던 좌석을 돌려준다 */
    void release(long slotId, int count);

    /** 좌석 수가 바뀌었을 때 카운터를 지운다. 다음 요청이 DB 값으로 다시 채운다 */
    void reset(long slotId);

    /** 화면에 보여 줄 남은 좌석. 카운터가 있는 시간대만 들어 있다 */
    Map<Long, Integer> remaining(Collection<Long> slotIds);

    /** 카운터가 없는 시간대를 DB 값으로 채운다 */
    void seed(long slotId, int remaining);

    SeatCounter NONE = new SeatCounter() {
        @Override
        public Hold tryHold(long slotId, int count, IntSupplier remainingInDb) {
            return Hold.UNAVAILABLE;
        }

        @Override
        public void release(long slotId, int count) {}

        @Override
        public void reset(long slotId) {}

        @Override
        public Map<Long, Integer> remaining(Collection<Long> slotIds) {
            return Map.of();
        }

        @Override
        public void seed(long slotId, int remaining) {}
    };
}
