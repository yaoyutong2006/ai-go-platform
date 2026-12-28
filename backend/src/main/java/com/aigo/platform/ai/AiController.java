package com.aigo.platform.ai;

import com.aigo.platform.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final KataGoService kataGoService;

    public AiController(KataGoService kataGoService) {
        this.kataGoService = kataGoService;
    }

    /** KataGo 引擎状态与各难度的搜索预算。 */
    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        return ApiResponse.ok(kataGoService.status());
    }
}
