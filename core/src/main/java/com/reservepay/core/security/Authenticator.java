package com.reservepay.core.security;

/** 접근 토큰으로 회원을 찾는다. 회원 플러그인이 제공 */
public interface Authenticator {

    /** 토큰이 없거나 만료됐으면 null */
    AuthMember authenticate(String accessToken);
}
