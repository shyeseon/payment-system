package com.reservepay.autopay.controller;

import com.reservepay.autopay.dto.ApproveRequest;
import com.reservepay.autopay.dto.AutoPayResponse;
import com.reservepay.autopay.dto.CreateAutoPayRequest;
import com.reservepay.autopay.service.AutoPayService;
import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Validated
public class AutoPayController {

    private final AutoPayService autoPayService;

    public AutoPayController(AutoPayService autoPayService) {
        this.autoPayService = autoPayService;
    }

    // ---- 사장님 ----

    @PostMapping("/owner/auto-payments")
    public Map<String, Object> create(@RequestBody @Validated CreateAutoPayRequest req, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.create(member.id(), req.orderId(), req.amount());
    }

    @PostMapping("/owner/auto-payments/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.cancel(member.id(), id);
    }

    @PostMapping("/owner/auto-payments/{id}/refund")
    public Map<String, Object> refund(@PathVariable Long id, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.refund(member.id(), id);
    }

    @GetMapping("/owner/auto-payments")
    public List<AutoPayResponse> ownerList(HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.ownerRequests(member.id()).stream().map(AutoPayResponse::from).toList();
    }

    // ---- 고객: 승인 대기 요청은 "내 예약" 화면에도 표시 (5.3) ----

    @GetMapping("/auto-payments")
    public List<AutoPayResponse> my(HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.memberRequests(member.id()).stream().map(AutoPayResponse::from).toList();
    }

    /** 승인 화면은 로그인 필수, 링크만으로는 승인 불가 (5.3) */
    @PostMapping("/auto-payments/{id}/approve")
    public Map<String, Object> approve(@PathVariable Long id, @RequestBody @Validated ApproveRequest req,
                                       HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.approve(member.id(), id, req.pointAmount(), req.confirmationToken());
    }

    @PostMapping("/auto-payments/{id}/decline")
    public Map<String, Object> decline(@PathVariable Long id, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return autoPayService.decline(member.id(), id);
    }
}
