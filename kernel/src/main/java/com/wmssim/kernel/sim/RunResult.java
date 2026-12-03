package com.wmssim.kernel.sim;

/** 仿真结果：指标 + trace 哈希 + 轨迹正文 + 两个输入哈希。 */
public record RunResult(
        Metrics metrics,
        String traceHash,
        String traceText,
        String layoutHash,
        String scenarioHash) {
}
