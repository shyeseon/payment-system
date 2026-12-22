package com.reservepay.operation.controller;

import com.reservepay.operation.service.StatusService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 기능별 상태. 화면이 결제 버튼을 끄거나 안내를 띄울 때 본다 — 명세 9.6 */
@RestController
public class StatusController {

    private final StatusService statusService;

    public StatusController(StatusService statusService) {
        this.statusService = statusService;
    }

    @GetMapping("/api/v1/status")
    public StatusService.Snapshot status() {
        return statusService.features(false);
    }
}
