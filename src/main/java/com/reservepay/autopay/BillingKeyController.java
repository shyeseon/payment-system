package com.reservepay.autopay;

import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 카드(빌링키) 등록 — 설계서 5.2. 카드정보는 PG 결제창에서 끝나고
 * 서버는 빌링키만 받아 암호화해 저장한다. 발급받은 PG에서만 쓸 수 있다.
 */
@RestController
@RequestMapping("/api/v1/billing-keys")
@Validated
public class BillingKeyController {

    private final BillingKeyMapper billingKeyMapper;
    private final TextEncryptor textEncryptor;
    private final String pgChannel;

    public BillingKeyController(BillingKeyMapper billingKeyMapper, TextEncryptor textEncryptor,
                                @Value("${reservepay.pg.channel:FAKE_A}") String pgChannel) {
        this.billingKeyMapper = billingKeyMapper;
        this.textEncryptor = textEncryptor;
        this.pgChannel = pgChannel;
    }

    public record RegisterRequest(@NotBlank @Size(max = 64) String billingKey,
                                  @NotBlank @Size(max = 50) String cardLabel) {}

    @PostMapping
    public Map<String, Object> register(@RequestBody @Validated RegisterRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        // 기존 활성 카드는 교체: 유니크 인덱스(활성 1장)와의 충돌을 피한다
        BillingKeyMapper.BillingKey active = billingKeyMapper.findActive(member.id());
        if (active != null) {
            billingKeyMapper.delete(active.id(), member.id());
        }
        Long id = billingKeyMapper.insert(member.id(), pgChannel, textEncryptor.encrypt(req.billingKey()),
                req.cardLabel());
        return Map.of("billingKeyId", id, "cardLabel", req.cardLabel());
    }

    @GetMapping
    public List<Map<String, Object>> my(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return billingKeyMapper.findByMember(member.id()).stream()
                .map(k -> {
                    java.util.Map<String, Object> row = new java.util.HashMap<>();
                    row.put("id", k.id());
                    row.put("cardLabel", k.cardLabel());
                    row.put("status", k.status());
                    row.put("blockReason", k.blockReason());
                    return (Map<String, Object>) row;
                }).toList();
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return Map.of("deleted", billingKeyMapper.delete(id, member.id()) > 0);
    }
}
