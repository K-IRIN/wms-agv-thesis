package com.wmssim.kernel.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.Layouts;
import org.junit.jupiter.api.Test;

class DeterminismTest {

    @Test
    void sameScenarioAndSeedProduceSameTraceHash() {
        Layout layout = LayoutCompiler.compile(Layouts.l1(), 6);
        Scenario scenario = new Scenario("L1-det", Layouts.l1(), 6, 100, 42, 5000, 24, "wave");

        RunResult first = new Simulator(layout, scenario, System::nanoTime).run();
        RunResult second = new Simulator(layout, scenario, System::nanoTime).run();

        assertEquals(24, first.metrics().completed);
        assertEquals(0, first.metrics().deadlockCount);
        assertEquals(first.traceHash(), second.traceHash());
        assertEquals(first.traceText(), second.traceText());
        assertEquals(first.scenarioHash(), second.scenarioHash());
    }

    @Test
    void differentSeedChangesTrace() {
        Layout layout = LayoutCompiler.compile(Layouts.l1(), 6);
        RunResult a = new Simulator(layout,
                new Scenario("L1-s42", Layouts.l1(), 6, 100, 42, 5000, 12, "wave"),
                System::nanoTime).run();
        RunResult b = new Simulator(layout,
                new Scenario("L1-s43", Layouts.l1(), 6, 100, 43, 5000, 12, "wave"),
                System::nanoTime).run();

        assertTrue(!a.traceHash().equals(b.traceHash()), "不同 seed 应产生不同轨迹");
    }
}
