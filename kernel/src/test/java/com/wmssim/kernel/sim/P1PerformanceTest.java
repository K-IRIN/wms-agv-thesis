package com.wmssim.kernel.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.Layouts;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class P1PerformanceTest {

    @Test
    void emptyScenarioReturnsImmediately() {
        Layout layout = LayoutCompiler.compile(Layouts.l1(), 6);
        Scenario scenario = new Scenario("empty", Layouts.l1(), 6, 100, 1, 1000, 0, "wave");
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            RunResult result = new Simulator(layout, scenario, System::nanoTime).run();
            assertEquals(0, result.metrics().ticks);
            assertEquals(0, result.metrics().completed);
        });
    }

    @Test
    void largestPresetCompletesWithinBudget() {
        Layout layout = LayoutCompiler.compile(Layouts.l3(), 14);
        Scenario scenario = new Scenario("L3-perf", Layouts.l3(), 14, 100, 42, 30000, 144, "wave");
        assertTimeoutPreemptively(Duration.ofSeconds(15), () -> {
            RunResult result = new Simulator(layout, scenario, System::nanoTime).run();
            assertEquals(144, result.metrics().completed);
            assertEquals(0, result.metrics().deadlockCount);
        });
    }
}
