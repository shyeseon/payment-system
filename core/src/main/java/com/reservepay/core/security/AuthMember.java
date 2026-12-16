package com.reservepay.core.security;

/** 로그인한 회원. 권한 이름의 뜻은 플러그인이 정한다 */
public record AuthMember(Long id, String name, String role) {}
