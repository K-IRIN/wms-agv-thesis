package com.wmssim.kernel.sim;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.Layouts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * M3 验收：14 车 / 144 单的密集场景必须全部完成、无死锁，且同 seed 轨迹可复现。
 *
 * <p>L3 是当前最密的布局：停车道只有一条、月台三座，收尾阶段很容易出现
 * “前车无路、后车占位”的环。M3 的租约让行与紧急清障就是为了让这个场景跑满。</p>
 */
class M3AcceptanceTest {

    @Test
    void fourteenVehiclesCompleteAllTasksAndRemainDeterministic() {
        var spec = Layouts.l3();
        Layout layout = LayoutCompiler.compile(spec, 14);
        var scenario = new Scenario("L3", spec, 14, 100, 42, 30_000, 144, "wave");

        RunResult first = new Simulator(layout, scenario, System::nanoTime).run();
        RunResult second = new Simulator(layout, scenario, System::nanoTime).run();

        assertEquals(144, first.metrics().completed, "全部任务应完成");
        assertEquals(0, first.metrics().deadlockCount, "不应出现 wait-for 死锁");
        assertEquals(first.traceHash(), second.traceHash(), "同 seed 轨迹哈希应一致");
    }
}
