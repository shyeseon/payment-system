package com.reservepay.contracts;

import java.util.List;

/** 화면이 불러와야 하는 외부 출처. 콘텐츠 보안 정책에서 허용한다 — 명세 13.6 */
public interface WebOrigins {

    /** 스크립트를 불러올 출처 */
    default List<String> scripts() {
        return List.of();
    }

    /** 아이프레임으로 여는 출처 */
    default List<String> frames() {
        return List.of();
    }

    /** 스크립트가 요청을 보내는 출처 */
    default List<String> connects() {
        return List.of();
    }
}
