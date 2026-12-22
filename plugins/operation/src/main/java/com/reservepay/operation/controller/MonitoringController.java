package com.reservepay.operation.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.operation.dto.ResolveRequest;
import com.reservepay.operation.model.Alert;
import com.reservepay.operation.service.ErrorCounter;
import com.reservepay.operation.service.OperationService;
import com.reservepay.operation.service.StatusService;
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

/** 운영자: 지표와 경보 — 명세 9.5, 15 */
@RestController
@RequestMapping("/api/v1/admin")
public class MonitoringController {

    private final StatusService statusService;
    private final OperationService operationService;
    private final ErrorCounter errorCounter;

    public MonitoringController(StatusService statusService, OperationService operationService,
                                ErrorCounter errorCounter) {
        this.statusService = statusService;
        this.operationService = operationService;
        this.errorCounter = errorCounter;
    }

    @GetMapping("/metrics")
    public Map<String, Object> metrics() {
        return Map.of(
                "metrics", statusService.allMetrics(),
                "errorCodes", errorCounter.countsByCode(),
                "features", statusService.features(true).features());
    }

    @GetMapping("/alerts")
    public List<Alert> alerts(@RequestParam(defaultValue = "OPEN") String status) {
        return operationService.alerts(status);
    }

    @PostMapping("/alerts/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable Long id, @RequestBody ResolveRequest req,
                                       HttpServletRequest request) {
        operationService.resolveAlert(id, req.note(), AuthFilter.requireMember(request).id());
        return Map.of("resolved", true);
    }
}
