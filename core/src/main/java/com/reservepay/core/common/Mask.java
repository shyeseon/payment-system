package com.reservepay.core.common;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 로그 가림 규칙 (설계서 15장).
 * 전화번호는 가운데 자리, 토큰은 앞 6자만 표시, 빌링키와 결제 비밀번호는 전부 가린다.
 * 값을 직접 찍을 때는 phone, token, hidden을 쓰고, text는 로그 한 줄 전체에 마지막으로 한 번 더 거는 안전망이다.
 */
public final class Mask {

    public static final String HIDDEN = "****";
    private static final int TOKEN_VISIBLE = 6;

    private static final String VALUE = "([^\\s\",&}\\])]+)";

    /** 전부 가리는 항목: 빌링키, 비밀번호, 카드 번호 */
    private static final Pattern HIDDEN_FIELD = Pattern.compile(
            "(?i)(\"?[a-z_]*(?:billing_?key|password|passwd|card_?number)\"?\\s*[=:]\\s*\"?)" + VALUE);

    /** 앞 6자만 남기는 항목: 토큰, 시크릿, 인증 헤더 */
    private static final Pattern TOKEN_FIELD = Pattern.compile(
            "(?i)(\"?[a-z_]*(?:token|secret|authorization|(?:secret|api|client|security)_?key)\"?\\s*[=:]\\s*\"?"
                    + "(?:(?:Bearer|Basic)\\s+)?)" + VALUE);

    private static final Pattern BEARER = Pattern.compile("(?i)(\\b(?:Bearer|Basic)\\s+)([A-Za-z0-9._~+/=-]{7,})");
    private static final Pattern JWT = Pattern.compile("()\\b(eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*)");
    private static final Pattern PG_KEY = Pattern.compile("()\\b((?:test|live)_g?[sc]k_[A-Za-z0-9]{6,})");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w.])(01[016789])[- ]?\\d{3,4}[- ]?(\\d{4})(?!\\w)");

    private Mask() {}

    /** 010-1234-5678 → 010-****-5678 */
    public static String phone(String value) {
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("\\D", "");
        if (digits.length() < 8) {
            return HIDDEN;
        }
        return digits.substring(0, 3) + "-" + HIDDEN + "-" + digits.substring(digits.length() - 4);
    }

    /** 앞 6자만 남긴다. 6자 이하면 전부 가린다 */
    public static String token(String value) {
        if (value == null) {
            return null;
        }
        if (value.endsWith(HIDDEN)) {
            return value;
        }
        return value.length() <= TOKEN_VISIBLE ? HIDDEN : value.substring(0, TOKEN_VISIBLE) + HIDDEN;
    }

    public static String hidden(String value) {
        return value == null ? null : HIDDEN;
    }

    /** 로그 문장 안에서 민감한 값으로 보이는 부분을 가린다. 여러 번 걸어도 결과가 같다 */
    public static String text(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = HIDDEN_FIELD.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + HIDDEN));
        out = tokens(TOKEN_FIELD, out);
        out = tokens(BEARER, out);
        out = tokens(JWT, out);
        out = tokens(PG_KEY, out);
        return PHONE.matcher(out).replaceAll("$1-" + Matcher.quoteReplacement(HIDDEN) + "-$2");
    }

    private static String tokens(Pattern pattern, String text) {
        return pattern.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + token(m.group(2))));
    }
}
