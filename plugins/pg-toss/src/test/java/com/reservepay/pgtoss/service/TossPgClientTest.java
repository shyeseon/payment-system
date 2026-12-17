package com.reservepay.pgtoss.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.reservepay.contracts.pg.PgClient.PgRef;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.contracts.pg.PgClient.PgStatus;
import com.reservepay.contracts.pg.PgClient.PgTransaction;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 토스 API 문서의 요청·응답 형식을 흉내 낸 로컬 서버로 어댑터를 검증한다 */
class TossPgClientTest {

    private static final PgRef REF = new PgRef("0123456789abcdef0123456789abcdef", "toss-key");
    private static final String DONE = """
            {"paymentKey":"toss-key","orderId":"0123456789abcdef0123456789abcdef","status":"DONE",
             "lastTransactionKey":"TX1","approvedAt":"2026-12-16T00:10:00+09:00","totalAmount":20000,"balanceAmount":20000}
            """;

    private HttpServer server;
    private TossPgClient client;
    private int status = 200;
    private String response = DONE;
    private String method;
    private String uri;
    private String body;
    private String authorization;
    private String idempotencyKey;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            method = ex.getRequestMethod();
            uri = ex.getRequestURI().toString();
            body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            authorization = ex.getRequestHeaders().getFirst("Authorization");
            idempotencyKey = ex.getRequestHeaders().getFirst("Idempotency-Key");
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        client = new TossPgClient("http://127.0.0.1:" + server.getAddress().getPort(), "test_sk_abc", "test_ck_abc");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void 할부_개월을_읽고_카드가_아니면_비워_둔다() {
        assertNull(client.confirm(REF, 20_000).installmentMonths());
        response = DONE.replace("\"totalAmount\"", "\"card\":{\"installmentPlanMonths\":3},\"totalAmount\"");
        assertEquals(3, client.confirm(REF, 20_000).installmentMonths());
        response = DONE.replace("\"totalAmount\"", "\"card\":null,\"totalAmount\"");
        assertNull(client.confirm(REF, 20_000).installmentMonths());
    }

    @Test
    void 승인_요청은_시크릿_키_인증과_멱등키를_보내고_결과를_정규화한다() {
        PgResult result = client.confirm(REF, 20_000);

        assertEquals("POST", method);
        assertEquals("/v1/payments/confirm", uri);
        assertEquals("Basic dGVzdF9za19hYmM6", authorization); // base64("test_sk_abc:")
        assertEquals("confirm-" + REF.paymentKey(), idempotencyKey);
        assertTrue(body.contains("\"orderId\":\"" + REF.paymentKey() + "\""), body);
        assertTrue(body.contains("\"amount\":20000"), body);
        assertEquals(PgStatus.APPROVED, result.status());
        assertEquals("toss-key", result.pgPaymentKey());
        assertEquals("TX1", result.pgTxId());
        assertEquals(20_000L, result.amount());
        assertEquals(0L, result.canceledAmount());
    }

    @Test
    void 카드사_거절은_실패다() {
        respond(403, "{\"code\":\"REJECT_CARD_COMPANY\",\"message\":\"거절\"}");
        assertEquals(PgStatus.FAILED, client.confirm(REF, 20_000).status());
    }

    @Test
    void 결과를_알_수_없는_오류는_실패로_단정하지_않는다() {
        respond(500, "<html>bad gateway</html>");
        assertEquals(PgStatus.UNKNOWN, client.confirm(REF, 20_000).status());
        respond(400, "{\"code\":\"ALREADY_PROCESSED_PAYMENT\"}");
        assertEquals(PgStatus.UNKNOWN, client.confirm(REF, 20_000).status());
        respond(409, "{\"code\":\"IDEMPOTENT_REQUEST_PROCESSING\"}");
        assertEquals(PgStatus.UNKNOWN, client.confirm(REF, 20_000).status());
    }

    @Test
    void 결제_키를_모르면_우리_결제_ID로_조회한다() {
        respond(404, "{\"code\":\"NOT_FOUND_PAYMENT\"}");
        assertEquals(PgStatus.NOT_FOUND, client.getPayment(new PgRef(REF.paymentKey(), null)).status());
        assertEquals("/v1/payments/orders/" + REF.paymentKey(), uri);
    }

    @Test
    void 부분취소는_환불_가능_잔액을_함께_보낸다() {
        respond(200, DONE.replace("DONE", "PARTIAL_CANCELED").replace("\"balanceAmount\":20000", "\"balanceAmount\":10000"));
        PgResult result = client.cancel(REF, 10_000, 20_000, "CANCEL", "refund-1-0");

        assertEquals("/v1/payments/toss-key/cancel", uri);
        assertEquals("refund-1-0", idempotencyKey);
        assertTrue(body.contains("\"refundableAmount\":20000"), body);
        assertEquals(PgStatus.PARTIAL_CANCELED, result.status());
        assertEquals(10_000L, result.canceledAmount());
    }

    @Test
    void 빌링키의_특수문자는_주소에서_인코딩된다() {
        client.chargeBillingKey("Z_t5/a+b=", "customer-key", REF, 20_000, "식사비");
        assertEquals("/v1/billing/Z_t5%2Fa%2Bb%3D", uri);
    }

    @Test
    void 거래_내역은_승인과_취소로_나누고_미승인은_뺀다() {
        respond(200, """
                [{"transactionKey":"T1","orderId":"o1","status":"DONE","amount":20000},
                 {"transactionKey":"T2","orderId":"o1","status":"CANCELED","amount":20000},
                 {"transactionKey":"T3","orderId":"o2","status":"ABORTED","amount":5000}]
                """);
        assertEquals(List.of(new PgTransaction("PAYMENT", "T1", "o1", 20_000),
                new PgTransaction("CANCEL", "T2", "o1", 20_000)),
                client.transactions(LocalDate.of(2026, 12, 16)).orElseThrow());
    }

    @Test
    void 거래_조회가_실패하면_빈_내역으로_넘기지_않고_중단한다() {
        respond(500, "{}");
        assertThrows(IllegalStateException.class, () -> client.transactions(LocalDate.of(2026, 12, 16)));
    }

    @Test
    void 시크릿_키가_없으면_기동하지_않는다() {
        assertThrows(IllegalStateException.class, () -> new TossPgClient("http://localhost", "", ""));
    }

    private void respond(int status, String response) {
        this.status = status;
        this.response = response;
    }
}
