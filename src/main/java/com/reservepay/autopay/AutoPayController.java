package com.reservepay.autopay;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import com.reservepay.restaurant.Restaurant;
import com.reservepay.restaurant.RestaurantMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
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
    private final AutoPayMapper autoPayMapper;
    private final RestaurantMapper restaurantMapper;

    public AutoPayController(AutoPayService autoPayService, AutoPayMapper autoPayMapper,
                             RestaurantMapper restaurantMapper) {
        this.autoPayService = autoPayService;
        this.autoPayMapper = autoPayMapper;
        this.restaurantMapper = restaurantMapper;
    }

    // ---- 사장님 ----

    public record CreateRequest(@NotNull Long orderId, @NotNull @Min(100) @Max(10_000_000) Long amount) {}

    @PostMapping("/owner/auto-payments")
    public Map<String, Object> create(@RequestBody @Validated CreateRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return autoPayService.create(member.id(), req.orderId(), req.amount());
    }

    @PostMapping("/owner/auto-payments/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return autoPayService.cancel(member.id(), id);
    }

    @PostMapping("/owner/auto-payments/{id}/refund")
    public Map<String, Object> refund(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return autoPayService.refund(member.id(), id);
    }

    @GetMapping("/owner/auto-payments")
    public List<AutoPayMapper.AutoPayRequest> ownerList(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        Restaurant restaurant = restaurantMapper.findByOwner(member.id());
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return autoPayMapper.findByRestaurant(restaurant.id());
    }

    // ---- 고객: 승인 대기 요청은 "내 예약" 화면에도 표시 (5.3) ----

    @GetMapping("/auto-payments")
    public List<AutoPayMapper.AutoPayRequest> my(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return autoPayMapper.findByMember(member.id());
    }

    public record ApproveRequest(@NotNull @Min(0) Long pointAmount, String confirmationToken) {}

    /** 승인 화면은 로그인 필수, 링크만으로는 승인 불가 (5.3) */
    @PostMapping("/auto-payments/{id}/approve")
    public Map<String, Object> approve(@PathVariable Long id, @RequestBody @Validated ApproveRequest req,
                                       HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return autoPayService.approve(member.id(), id, req.pointAmount(), req.confirmationToken());
    }

    @PostMapping("/auto-payments/{id}/decline")
    public Map<String, Object> decline(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return autoPayService.decline(member.id(), id);
    }
}
