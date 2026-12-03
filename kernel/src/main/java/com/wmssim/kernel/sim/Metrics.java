package com.wmssim.kernel.sim;

import java.util.List;
import java.util.Locale;

/**
 * 一次运行的指标。墙钟字段（tick_p50/p95/p99、wall_ms）只出现在这里，
 * 绝不进 trace；它们不影响哈希。
 */
public final class Metrics {

    public int ticks;
    public int completed;
    public int cancelled;
    public int makespan;
    public int makespanReturn;
    public double throughput;
    public double avgWait;
    public double p95Wait;
    public double emptyRate;
    public double utilization;
    public int deadlockCount;
    public int conflictWaits;
    public int chargeWait;
    public double tickP50Ms;
    public double tickP95Ms;
    public double tickP99Ms;
    public double wallMs;

    public static double percentile(List<Long> values, double percentile) {
        if (values.isEmpty()) {
            return 0.0;
        }
        long[] sorted = values.stream().mapToLong(Long::longValue).sorted().toArray();
        int index = (int) Math.ceil(percentile / 100.0 * sorted.length) - 1;
        index = Math.max(0, Math.min(sorted.length - 1, index));
        return sorted[index];
    }

    public static double percentileOfInts(List<Integer> values, double percentile) {
        if (values.isEmpty()) {
            return 0.0;
        }
        int[] sorted = values.stream().mapToInt(Integer::intValue).sorted().toArray();
        int index = (int) Math.ceil(percentile / 100.0 * sorted.length) - 1;
        index = Math.max(0, Math.min(sorted.length - 1, index));
        return sorted[index];
    }

    public static double average(List<Integer> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        long sum = 0;
        for (int value : values) {
            sum += value;
        }
        return sum / (double) values.size();
    }

    public String toJson(String layoutHash, String scenarioHash, String traceHash, int seed) {
        return "{\n"
                + "  \"layout_hash\": \"" + layoutHash + "\",\n"
                + "  \"scenario_hash\": \"" + scenarioHash + "\",\n"
                + "  \"trace_hash\": \"" + traceHash + "\",\n"
                + "  \"seed\": " + seed + ",\n"
                + "  \"ticks\": " + ticks + ",\n"
                + "  \"completed\": " + completed + ",\n"
                + "  \"cancelled\": " + cancelled + ",\n"
                + "  \"makespan\": " + makespan + ",\n"
                + "  \"makespan_return\": " + makespanReturn + ",\n"
                + "  \"throughput\": " + num(throughput) + ",\n"
                + "  \"avg_wait\": " + num(avgWait) + ",\n"
                + "  \"p95_wait\": " + num(p95Wait) + ",\n"
                + "  \"empty_rate\": " + num(emptyRate) + ",\n"
                + "  \"utilization\": " + num(utilization) + ",\n"
                + "  \"deadlock_count\": " + deadlockCount + ",\n"
                + "  \"conflict_waits\": " + conflictWaits + ",\n"
                + "  \"charge_wait\": " + chargeWait + ",\n"
                + "  \"tick_p50_ms\": " + num(tickP50Ms) + ",\n"
                + "  \"tick_p95_ms\": " + num(tickP95Ms) + ",\n"
                + "  \"tick_p99_ms\": " + num(tickP99Ms) + ",\n"
                + "  \"wall_ms\": " + num(wallMs) + "\n"
                + "}\n";
    }

    private static String num(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }
}
