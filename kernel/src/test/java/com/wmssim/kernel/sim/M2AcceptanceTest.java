package com.wmssim.kernel.sim;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.Layouts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2 验收：24 车 / 48 单必须全部完成，且不能出现死锁。
 */
class M2AcceptanceTest {

    @Test
    void twentyFourVehiclesCompleteFortyEightTasks() {
        var spec = Layouts.m2();
        Layout layout = LayoutCompiler.compile(spec, 24);
        var scenario = new Scenario("M2", spec, 24, 100, 42, 30_000, 48, "wave");

        RunResult result = new Simulator(layout, scenario, System::nanoTime).run();

        assertEquals(48, result.metrics().completed, "全部任务应完成");
        assertEquals(0, result.metrics().deadlockCount, "不应出现死锁");
        assertTrue(result.metrics().ticks < 1_500, "tick 数应在合理范围");
    }
}
