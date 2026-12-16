package com.reservepay.autopay.controller;

import com.reservepay.autopay.dto.CardResponse;
import com.reservepay.autopay.dto.RegisterCardRequest;
import com.reservepay.autopay.service.BillingKeyService;
import com.reservepay.core.security.AuthFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/billing-keys")
@Validated
public class BillingKeyController {

    private final BillingKeyService billingKeyService;

    public BillingKeyController(BillingKeyService billingKeyService) {
        this.billingKeyService = billingKeyService;
    }

    @PostMapping
    public Map<String, Object> register(@RequestBody @Validated RegisterCardRequest req, HttpServletRequest request) {
        return billingKeyService.register(AuthFilter.requireMember(request).id(), req.authKey());
    }

    @GetMapping
    public List<CardResponse> my(HttpServletRequest request) {
        return billingKeyService.findByMember(AuthFilter.requireMember(request).id()).stream()
                .map(CardResponse::from).toList();
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest request) {
        return Map.of("deleted", billingKeyService.delete(AuthFilter.requireMember(request).id(), id));
    }
}
