package com.reservepay.core.plugin;

import java.util.List;
import java.util.Map;

/**
 * 플러그인 하나의 설명. 각 플러그인의 자동 구성 클래스가 구현한다.
 * 플러그인끼리는 직접 의존하지 않고 {@code contracts} 모듈의 인터페이스와 이벤트로만 만난다.
 */
public interface Plugin {

    /** 테이블 정의는 {@code schema/{id}.sql}에 둔다. 없으면 테이블이 없는 플러그인이다 */
    String id();

    /** 테이블을 만드는 순서. 외래 키로 참조하는 플러그인보다 커야 한다 */
    int order();

    /** 로그인 없이 부를 수 있는 주소 */
    default List<String> publicPaths() {
        return List.of();
    }

    /** 주소 앞부분 → 필요한 권한. 예: {@code /api/v1/admin/} → {@code ADMIN} */
    default Map<String, String> requiredRoles() {
        return Map.of();
    }
}
