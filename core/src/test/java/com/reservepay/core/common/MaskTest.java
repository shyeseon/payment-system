package com.reservepay.core.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MaskTest {

    @Test
    void 전화번호는_가운데_자리를_가린다() {
        assertEquals("010-****-5678", Mask.phone("010-1234-5678"));
        assertEquals("010-****-5678", Mask.phone("01012345678"));
        assertEquals("고객 연락처 010-****-5678 확인", Mask.text("고객 연락처 010-1234-5678 확인"));
        assertEquals("phone=010-****-5678", Mask.text("phone=01012345678"));
    }

    @Test
    void 전화번호가_아닌_숫자는_그대로_둔다() {
        assertEquals("orderId=20261222010123456789 amount=20000", Mask.text("orderId=20261222010123456789 amount=20000"));
        assertEquals("traceId=ab01012345678cd", Mask.text("traceId=ab01012345678cd"));
        assertEquals("2026-12-22T15:03:02.833+09:00", Mask.text("2026-12-22T15:03:02.833+09:00"));
    }

    @Test
    void 토큰은_앞_6자만_남긴다() {
        assertEquals("abcdef****", Mask.token("abcdefghijklmn"));
        assertEquals("****", Mask.token("abc"));
        assertEquals("confirmationToken=abcdef****", Mask.text("confirmationToken=abcdefghijklmn"));
        assertEquals("{\"refresh_token\":\"abcdef****\",\"memberId\":3}",
                Mask.text("{\"refresh_token\":\"abcdefghijklmn\",\"memberId\":3}"));
        assertEquals("Authorization: Basic dGVzdF****", Mask.text("Authorization: Basic dGVzdF9za19hYmM6"));
        assertEquals("sent Bearer abcdef**** ok", Mask.text("sent Bearer abcdefghijklmn ok"));
        assertEquals("jwt eyJhbG**** end", Mask.text("jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJl end"));
        assertEquals("key test_s**** used", Mask.text("key test_sk_abcdefghijklmnop used"));
        assertEquals("TOSS_SECRET_KEY=test_s****", Mask.text("TOSS_SECRET_KEY=test_sk_abcdefghijklmnop"));
    }

    @Test
    void 빌링키와_비밀번호는_전부_가린다() {
        assertEquals("billingKey=**** memberId=3", Mask.text("billingKey=bk_1234567890 memberId=3"));
        assertEquals("{\"email\":\"a@b.io\",\"password\":\"****\"}", Mask.text("{\"email\":\"a@b.io\",\"password\":\"secret123!\"}"));
        assertEquals("rawPassword: ****", Mask.text("rawPassword: 123456"));
        assertEquals("****", Mask.hidden("123456"));
    }

    @Test
    void 가릴_것이_없으면_그대로이고_여러_번_걸어도_같다() {
        String plain = "alert opened key=pg.circuit.TOSS message=PG 채널 TOSS 연속 실패 paymentKey=pay_123 orderId=7";
        assertEquals(plain, Mask.text(plain));
        String once = Mask.text("token=abcdefghijklmn phone=010-1234-5678 password=1234 Bearer abcdefghijklmn");
        assertEquals(once, Mask.text(once));
    }
}
