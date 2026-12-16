package com.reservepay.point.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.point.service.PointService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/points")
public class PointController {

    private final PointService pointService;

    public PointController(PointService pointService) {
        this.pointService = pointService;
    }

    @GetMapping
    public Map<String, Object> my(HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return pointService.view(member.id());
    }
}
