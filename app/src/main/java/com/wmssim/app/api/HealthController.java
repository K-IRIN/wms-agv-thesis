package com.wmssim.app.api;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 冒烟接口：证明壳能启动、能路由；真正的 run/replay 接口在 M5。 */
@RestController
@RequestMapping("/api")
public class HealthController {

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "status", "ok",
                "service", "wms-sim",
                "version", "0.1.0-SNAPSHOT");
    }
}
