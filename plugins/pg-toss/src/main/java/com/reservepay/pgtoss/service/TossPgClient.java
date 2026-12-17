package com.reservepay.pgtoss.service;

import com.reservepay.contracts.SharedErrors;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.core.exception.ApiException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 토스페이먼츠 코어 API 어댑터 (https://docs.tosspayments.com/reference).
 * 우리 결제 ID(32자)를 토스의 orderId로 쓰고, 토스가 발급한 paymentKey는 pgPaymentKey로 저장한다.
 */
@Component
@ConditionalOnExpression("'${reservepay.pg.channels}'.contains('TOSS')")
public class TossPgClient implements PgClient {

    public static final String CHANNEL = "TOSS";

    private static final Logger log = LoggerFactory.getLogger(TossPgClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60); // 자동결제·거래 조회는 최대 60초 (토스 문서)
    private static final int PAGE_SIZE = 5000;

    /** 4xx지만 결과가 확정되지 않은 오류. 실패로 단정하지 않고 조회로 확인한다 */
    private static final Set<String> UNRESOLVED_CODES = Set.of(
            "ALREADY_PROCESSED_PAYMENT", "ALREADY_PROCESSING_REQUEST", "IDEMPOTENT_REQUEST_PROCESSING",
            "PROVIDER_ERROR", "NOT_MATCHES_REFUNDABLE_AMOUNT", "ALREADY_CANCELED_PAYMENT");

    private final RestClient http;
    private final String clientKey;
    private final ObjectMapper mapper = new ObjectMapper();

    public TossPgClient(@Value("${TOSS_BASE_URL:https://api.tosspayments.com}") String baseUrl,
                        @Value("${TOSS_SECRET_KEY:}") String secretKey,
                        @Value("${TOSS_CLIENT_KEY:}") String clientKey) {
        if (secretKey.isBlank()) {
            throw new IllegalStateException("토스페이먼츠 시크릿 키가 없음: 환경 변수 TOSS_SECRET_KEY를 설정하세요 "
                    + "(키 없이 테스트하려면 PG_CHANNELS=FAKE_A)");
        }
        this.clientKey = clientKey;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        // 시크릿 키 뒤에 콜론을 붙여 인코딩 (비밀번호 없음)
        String basic = Base64.getEncoder().encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + basic).build();
    }

    @Override
    public String channel() {
        return CHANNEL;
    }

    @Override
    public Set<Capability> capabilities() {
        return EnumSet.allOf(Capability.class);
    }

    @Override
    public String clientKey() {
        return clientKey;
    }

    @Override
    public boolean requiresPgPaymentKey() {
        return true;
    }

    @Override
    public PgResult confirm(PgRef ref, long amount) {
        return toResult(post("/v1/payments/confirm", "confirm-" + ref.paymentKey(),
                Map.of("paymentKey", ref.pgPaymentKey(), "orderId", ref.paymentKey(), "amount", amount)));
    }

    @Override
    public PgResult getPayment(PgRef ref) {
        Response res = ref.pgPaymentKey() != null
                ? send(HttpMethod.GET, "/v1/payments/{key}", null, null, ref.pgPaymentKey())
                : send(HttpMethod.GET, "/v1/payments/orders/{orderId}", null, null, ref.paymentKey());
        return res.status() == 404 ? PgResult.notFound() : toResult(res);
    }

    @Override
    public PgResult cancel(PgRef ref, long cancelAmount, long remaining, String reason, String idempotencyKey) {
        return toResult(post("/v1/payments/{key}/cancel", idempotencyKey,
                Map.of("cancelReason", reason, "cancelAmount", cancelAmount, "refundableAmount", remaining),
                ref.pgPaymentKey()));
    }

    @Override
    public IssuedBillingKey issueBillingKey(String authKey, String customerKey) {
        Response res = post("/v1/billing/authorizations/issue", null,
                Map.of("authKey", authKey, "customerKey", customerKey));
        if (!res.ok()) {
            log.warn("toss billing key issue failed status={} code={}", res.status(), res.code());
            throw new ApiException(SharedErrors.PAY_3010, Map.of("pgCode", res.code()));
        }
        return new IssuedBillingKey(res.body().path("billingKey").asString(),
                "카드 " + res.body().path("card").path("number").asString(""));
    }

    @Override
    public PgResult chargeBillingKey(String billingKey, String customerKey, PgRef ref, long amount, String orderName) {
        return toResult(post("/v1/billing/{billingKey}", "charge-" + ref.paymentKey(),
                Map.of("customerKey", customerKey, "orderId", ref.paymentKey(), "orderName", orderName,
                        "amount", amount), billingKey));
    }

    /** 거래 조회 — 승인과 취소가 각각 한 건의 거래로 온다 */
    @Override
    public Optional<List<PgTransaction>> transactions(LocalDate date) {
        List<PgTransaction> all = new ArrayList<>();
        String cursor = "";
        while (true) {
            Response res = send(HttpMethod.GET,
                    "/v1/transactions?startDate={s}&endDate={e}&limit={l}"
                            + (cursor.isEmpty() ? "" : "&startingAfter={c}"), null, null,
                    cursor.isEmpty() ? new Object[]{date + "T00:00:00", date + "T23:59:59", PAGE_SIZE}
                            : new Object[]{date + "T00:00:00", date + "T23:59:59", PAGE_SIZE, cursor});
            if (!res.ok()) {
                // 일부만 받고 대사하면 정상 건이 불일치로 보류되므로 중단한다
                throw new IllegalStateException("토스 거래 조회 실패: " + res.status() + " " + res.code());
            }
            for (JsonNode t : res.body()) {
                cursor = t.path("transactionKey").asString();
                String type = switch (t.path("status").asString("")) {
                    case "DONE" -> "PAYMENT";
                    case "CANCELED", "PARTIAL_CANCELED" -> "CANCEL";
                    default -> null; // 승인되지 않은 거래는 대사 대상이 아님
                };
                if (type != null) {
                    all.add(new PgTransaction(type, cursor, t.path("orderId").asString(),
                            Math.abs(t.path("amount").asLong())));
                }
            }
            if (res.body().size() < PAGE_SIZE) {
                return Optional.of(all);
            }
        }
    }

    private PgResult toResult(Response res) {
        if (res.ok()) {
            JsonNode p = res.body();
            long total = p.path("totalAmount").asLong();
            return new PgResult(mapStatus(p.path("status").asString("")), text(p, "paymentKey"),
                    text(p, "lastTransactionKey"), total, total - p.path("balanceAmount").asLong(),
                    instant(text(p, "approvedAt")), installmentMonths(p), text(p, "status"));
        }
        // 5xx·429·인증 오류·미확정 코드는 결과를 모르는 것이지 실패가 아니다 (9.3)
        boolean unresolved = res.status() >= 500 || res.status() == 429 || res.status() == 401
                || UNRESOLVED_CODES.contains(res.code());
        log.warn("toss api error status={} code={}", res.status(), res.code());
        return unresolved ? PgResult.unknown(res.code()) : PgResult.failed(res.code());
    }

    static PgStatus mapStatus(String status) {
        return switch (status) {
            case "IN_PROGRESS" -> PgStatus.AUTHENTICATED;
            case "DONE" -> PgStatus.APPROVED;
            case "PARTIAL_CANCELED" -> PgStatus.PARTIAL_CANCELED;
            case "CANCELED" -> PgStatus.CANCELED;
            case "ABORTED", "EXPIRED" -> PgStatus.FAILED;
            default -> PgStatus.UNKNOWN; // READY, WAITING_FOR_DEPOSIT, 모르는 상태값 (6.3)
        };
    }

    private Response post(String path, String idempotencyKey, Map<String, Object> body, Object... uriVars) {
        return send(HttpMethod.POST, path, idempotencyKey, body, uriVars);
    }

    private Response send(HttpMethod method, String path, String idempotencyKey, Object body, Object... uriVars) {
        RestClient.RequestBodySpec spec = http.method(method).uri(path, uriVars);
        if (idempotencyKey != null) {
            spec.header("Idempotency-Key", idempotencyKey);
        }
        if (body != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(mapper.writeValueAsBytes(body));
        }
        return spec.exchange((req, res) -> {
            byte[] bytes = res.getBody().readAllBytes();
            JsonNode json;
            try {
                json = mapper.readTree(bytes);
            } catch (Exception e) {
                json = mapper.createObjectNode(); // 게이트웨이 오류 등 JSON이 아닌 응답
            }
            return new Response(res.getStatusCode().value(), json);
        });
    }

    private record Response(int status, JsonNode body) {
        boolean ok() {
            return status >= 200 && status < 300;
        }

        String code() {
            return body.path("code").asString("HTTP_" + status);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asString();
    }

    /** 카드 결제가 아니면 card가 null */
    private static Integer installmentMonths(JsonNode payment) {
        JsonNode months = payment.path("card").path("installmentPlanMonths");
        return months.isNumber() ? months.asInt() : null;
    }

    private static Instant instant(String iso) {
        return iso == null ? null : OffsetDateTime.parse(iso).toInstant();
    }
}
