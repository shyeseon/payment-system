package com.reservepay.point;

import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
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
        Member member = AuthFilter.requireMember(request);
        return pointService.view(member.id());
    }
}
