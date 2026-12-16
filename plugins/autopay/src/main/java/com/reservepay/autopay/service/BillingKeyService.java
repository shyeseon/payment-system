package com.reservepay.autopay.service;

import com.reservepay.autopay.mapper.BillingKeyMapper;
import com.reservepay.autopay.model.BillingKey;
import com.reservepay.contracts.AutoPayRequirement;
import com.reservepay.contracts.CardCharges;
import com.reservepay.contracts.CardCharges.IssuedCard;
import com.reservepay.contracts.event.DemoCardIssued;
import java.util.List;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;

/**
 * 카드(빌링키) 등록 — 명세 5.2. 카드정보는 PG 결제창에서 끝나고
 * 서버는 빌링키만 받아 암호화해 저장한다. 발급받은 PG에서만 쓸 수 있다.
 */
@Service
public class BillingKeyService implements AutoPayRequirement {

    private final BillingKeyMapper billingKeyMapper;
    private final TextEncryptor textEncryptor;
    private final CardCharges charges;

    public BillingKeyService(BillingKeyMapper billingKeyMapper, TextEncryptor textEncryptor, CardCharges charges) {
        this.billingKeyMapper = billingKeyMapper;
        this.textEncryptor = textEncryptor;
        this.charges = charges;
    }

    public Map<String, Object> register(Long memberId, String authKey) {
        IssuedCard issued = charges.issueCard(memberId, authKey);
        // 기존 활성 카드는 교체: 유니크 인덱스(활성 1장)와의 충돌을 피한다
        BillingKey active = billingKeyMapper.findActive(memberId);
        if (active != null) {
            billingKeyMapper.delete(active.id(), memberId);
        }
        Long id = save(memberId, issued.pgChannel(), issued.billingKey(), issued.cardLabel());
        return Map.of("billingKeyId", id, "cardLabel", issued.cardLabel());
    }

    public List<BillingKey> findByMember(Long memberId) {
        return billingKeyMapper.findByMember(memberId);
    }

    public boolean delete(Long memberId, Long id) {
        return billingKeyMapper.delete(id, memberId) > 0;
    }

    @EventListener
    public void saveDemoCard(DemoCardIssued event) {
        save(event.memberId(), event.pgChannel(), event.billingKey(), event.cardLabel());
    }

    @Override
    public Kind kind() {
        return Kind.CARD;
    }

    @Override
    public boolean satisfiedBy(Long memberId) {
        return billingKeyMapper.findActive(memberId) != null;
    }

    private Long save(Long memberId, String pgChannel, String billingKey, String cardLabel) {
        return billingKeyMapper.insert(memberId, pgChannel, textEncryptor.encrypt(billingKey), cardLabel);
    }
}
