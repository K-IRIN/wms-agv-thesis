package com.wmssim.kernel.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.Layouts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** 从 trace 反查 I1–I3：一格一车、不换位、每 tick 每车最多一步。 */
class MovementInvariantTest {

    private static final Pattern TICK = Pattern.compile("\"tick\":(\\d+)");
    private static final Pattern AGV = Pattern.compile("\"agv\":(\\d+)");
    private static final Pattern FROM = Pattern.compile("\"from\":\\[(\\d+),(\\d+)\\]");
    private static final Pattern TO = Pattern.compile("\"to\":\\[(\\d+),(\\d+)\\]");

    @Test
    void traceNeverMovesTwoAgvsIntoOneCellOrSwapsThem() {
        Layout layout = LayoutCompiler.compile(Layouts.l1(), 6);
        Scenario scenario = new Scenario("L1-invariants", Layouts.l1(), 6, 100, 42, 5000, 24, "wave");
        RunResult result = new Simulator(layout, scenario, System::nanoTime).run();

        Map<Integer, List<Move>> byTick = new HashMap<>();
        for (String line : result.traceText().split("\n")) {
            if (!line.contains("\"type\":\"AGV_MOVED\"")) {
                continue;
            }
            int tick = intOf(TICK, line);
            int agv = intOf(AGV, line);
            int[] from = pairOf(FROM, line);
            int[] to = pairOf(TO, line);
            byTick.computeIfAbsent(tick, key -> new ArrayList<>())
                    .add(new Move(agv, from[0], from[1], to[0], to[1]));
        }

        assertFalse(byTick.isEmpty(), "trace 里应有移动事件");
        for (Map.Entry<Integer, List<Move>> entry : byTick.entrySet()) {
            List<Move> moves = entry.getValue();
            Set<String> destinations = new HashSet<>();
            Set<Integer> agvs = new HashSet<>();
            Set<String> directed = new HashSet<>();
            for (Move move : moves) {
                assertTrue(agvs.add(move.agv), "同一 tick 同一车移动两次: " + entry.getKey());
                assertTrue(destinations.add(move.to()), "同一 tick 两车进入同一格: " + move.to());
                directed.add(move.from() + "->" + move.to());
            }
            for (Move move : moves) {
                assertFalse(directed.contains(move.to() + "->" + move.from()),
                        "同一 tick 发生换位: " + move.from() + " <-> " + move.to());
            }
        }
        assertEquals(24, result.metrics().completed);
    }

    private static int intOf(Pattern pattern, String line) {
        Matcher matcher = pattern.matcher(line);
        assertTrue(matcher.find(), "缺少字段 " + pattern + " in " + line);
        return Integer.parseInt(matcher.group(1));
    }

    private static int[] pairOf(Pattern pattern, String line) {
        Matcher matcher = pattern.matcher(line);
        assertTrue(matcher.find(), "缺少坐标 " + pattern + " in " + line);
        return new int[] {Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))};
    }

    private record Move(int agv, int fx, int fy, int tx, int ty) {
        String from() {
            return "[" + fx + "," + fy + "]";
        }

        String to() {
            return "[" + tx + "," + ty + "]";
        }
    }
}
