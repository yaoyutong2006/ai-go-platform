package com.aigo.platform.user;

import com.aigo.platform.ai.KataGoService;
import com.aigo.platform.common.ApiResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class UserController {

    private final UserRepository users;
    private final UserStatisticsService userStatisticsService;
    private final KataGoService kataGoService;

    public UserController(UserRepository u, UserStatisticsService userStatisticsService, KataGoService kataGoService) {
        this.users = u;
        this.userStatisticsService = userStatisticsService;
        this.kataGoService = kataGoService;
    }

    @GetMapping("/health")
    public ApiResponse<?> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", "ai-go-platform");
        data.put("status", "UP");
        data.put("katago", kataGoService.status().get("state"));
        return ApiResponse.ok(data);
    }

    @GetMapping("/user/profile")
    public ApiResponse<?> profile(Authentication a) {
        SysUser u = users.findByUsername(a.getName()).orElseThrow();
        return ApiResponse.ok(Map.of(
                "id", u.getId(),
                "username", u.getUsername(),
                "email", u.getEmail(),
                "role", u.getRole()
        ));
    }

    @GetMapping("/user/stats")
    public ApiResponse<?> stats(Authentication a) {
        SysUser u = users.findByUsername(a.getName()).orElseThrow();
        return ApiResponse.ok(userStatisticsService.getStats(u.getId()));
    }
}
