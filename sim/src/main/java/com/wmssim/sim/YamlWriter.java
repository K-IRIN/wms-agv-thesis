package com.wmssim.sim;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.Edge;
import com.wmssim.kernel.sim.Scenario;
import java.util.Locale;

/** 把内置布局写成 YAML；输出格式与 ScenarioLoader 互为逆运算。 */
public final class YamlWriter {

    private YamlWriter() {
    }

    public static String toYaml(Scenario scenario) {
        StringBuilder out = new StringBuilder(4096);
        out.append("name: ").append(scenario.name()).append('\n');
        out.append("width: ").append(scenario.layout().width()).append('\n');
        out.append("height: ").append(scenario.layout().height()).append('\n');
        out.append("fleet:  { count: ").append(scenario.fleet())
                .append(", battery: ").append(scenario.battery()).append(" }\n");
        out.append("tasks:  { generator: ").append(scenario.generator())
                .append(", total: ").append(scenario.taskTotal()).append(" }\n");
        out.append("max_tick: ").append(scenario.maxTick()).append('\n');
        out.append("seed: ").append(scenario.seed()).append('\n');

        out.append("cells:\n");
        for (Cell cell : scenario.layout().cells()) {
            out.append("  - { x: ").append(cell.pos().x())
                    .append(", y: ").append(cell.pos().y())
                    .append(", kind: ").append(cell.kind().name().toLowerCase(Locale.ROOT));
            if (cell.deadEnd()) {
                out.append(", dead_end: true");
            }
            if (cell.bypass()) {
                out.append(", bypass: true");
            }
            if (cell.waiting()) {
                out.append(", waiting: true");
            }
            out.append(" }\n");
        }

        out.append("edges:\n");
        for (Edge edge : scenario.layout().edges()) {
            out.append("  - [").append(edge.from().x()).append(", ").append(edge.from().y())
                    .append(", ").append(edge.to().x()).append(", ").append(edge.to().y())
                    .append("]\n");
        }
        return out.toString();
    }
}
