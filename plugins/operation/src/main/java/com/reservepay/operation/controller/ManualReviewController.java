package com.reservepay.operation.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.operation.service.OperationService;
import com.reservepay.operation.dto.ManualReviewResponse;
import com.reservepay.operation.dto.ResolveRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 운영자: 수동 확인 큐 — 명세 9.5 */
@RestController
@RequestMapping("/api/v1/admin/manual-reviews")
public class ManualReviewController {

    private final OperationService operationService;

    public ManualReviewController(OperationService operationService) {
        this.operationService = operationService;
    }

    @GetMapping
    public List<ManualReviewResponse> list(@RequestParam(defaultValue = "OPEN") String status) {
        return operationService.reviews(status).stream().map(ManualReviewResponse::from).toList();
    }

    @PostMapping("/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable Long id, @RequestBody ResolveRequest req,
                                       HttpServletRequest request) {
        AuthMember admin = AuthFilter.requireMember(request);
        operationService.resolveReview(id, req.note(), admin.id());
        return Map.of("resolved", true);
    }
}
