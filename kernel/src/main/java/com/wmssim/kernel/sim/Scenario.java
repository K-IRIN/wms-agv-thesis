package com.wmssim.kernel.sim;

import com.wmssim.kernel.layout.LayoutSpec;

/**
 * 一次仿真的输入：布局 + 车队 + 任务 + 随机种子。
 *
 * @param taskTotal  wave 模式下总任务数
 * @param generator  P1 只支持 wave（在途窗口 ≤ fleet，完成一个补一个）
 */
public record Scenario(
        String name,
        LayoutSpec layout,
        int fleet,
        int battery,
        int seed,
        int maxTick,
        int taskTotal,
        String generator) {

    public Scenario {
        if (fleet <= 0) {
            throw new IllegalArgumentException("fleet 必须为正");
        }
        if (maxTick <= 0) {
            throw new IllegalArgumentException("maxTick 必须为正");
        }
        if (taskTotal < 0) {
            throw new IllegalArgumentException("taskTotal 不能为负");
        }
    }
}
