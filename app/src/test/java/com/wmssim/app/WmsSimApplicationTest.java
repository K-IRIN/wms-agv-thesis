package com.wmssim.app;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wmssim.app.api.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 不启用 Spring TestContext：M0 只验证壳能装配起来。
 * （Mockito 的 inline mock maker 需要自 attach，在受限环境里会失败；这里用不到 mock。）
 */
class WmsSimApplicationTest {

    @Test
    void contextLoads() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(WmsSimApplication.class)
                .web(WebApplicationType.NONE)
                .run()) {
            assertTrue(context.isActive(), "应用上下文应处于激活状态");
            assertNotNull(context.getBean(HealthController.class), "HealthController 应被组件扫描到");
        }
    }
}
