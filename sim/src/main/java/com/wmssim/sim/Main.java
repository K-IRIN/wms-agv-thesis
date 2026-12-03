package com.wmssim.sim;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.LayoutException;
import com.wmssim.kernel.layout.Layouts;
import com.wmssim.kernel.layout.Violation;
import com.wmssim.kernel.sim.RunResult;
import com.wmssim.kernel.sim.Scenario;
import com.wmssim.kernel.sim.Simulator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * P1 命令行入口。
 *
 * <pre>
 *   --preset L1|L2|L3|M2 --seed 42 --max-tick 30000 --out runs/L1-42
 *   --scenario scenarios/L1.yaml --validate-only
 *   --emit-presets scenarios
 * </pre>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (LayoutException e) {
            System.err.println(e.getMessage());
            System.exit(2);
        } catch (Exception e) {
            System.err.println("ERROR: " + e.getMessage());
            e.printStackTrace();
            System.exit(2);
        }
    }

    private static void run(String[] args) throws IOException {
        Map<String, String> options = parse(args);
        if (options.containsKey("emit-presets")) {
            emitPresets(Path.of(options.get("emit-presets")));
            return;
        }

        Scenario scenario = loadScenario(options);

        if (options.containsKey("validate-only")) {
            List<Violation> violations = LayoutCompiler.validate(scenario.layout(), scenario.fleet());
            if (violations.isEmpty()) {
                System.out.println("OK: 布局 " + scenario.layout().name() + " 通过 A1–A6");
                return;
            }
            violations.forEach(violation -> System.out.println(violation));
            System.exit(1);
        }

        Layout layout = LayoutCompiler.compile(scenario.layout(), scenario.fleet());
        if (options.containsKey("seeds")) {
            runSeeds(layout, scenario, Integer.parseInt(options.get("seeds")));
            return;
        }
        Simulator simulator = new Simulator(layout, scenario, System::nanoTime);
        RunResult result = simulator.run();

        Path out = Path.of(options.getOrDefault("out",
                "runs/" + scenario.name() + "-seed" + scenario.seed()));
        RunWriter.write(out, scenario, result);

        int total = simulator.tasks().size();
        System.out.printf(Locale.ROOT,
                "layout=%s fleet=%d tasks=%d/%d ticks=%d makespan=%d p95_wait=%.1f "
                        + "empty=%.3f deadlock=%d trace=%s%n",
                layout.name(), scenario.fleet(), result.metrics().completed, total,
                result.metrics().ticks, result.metrics().makespan, result.metrics().p95Wait,
                result.metrics().emptyRate, result.metrics().deadlockCount, result.traceHash());
        System.out.println("out=" + out.toAbsolutePath());

        if (result.metrics().completed != total) {
            System.err.printf("INCOMPLETE tick=%d completed=%d/%d%n",
                    result.metrics().ticks, result.metrics().completed, total);
            for (var agv : simulator.agvs()) {
                System.err.printf("  agv %d pos=%s status=%s purpose=%s task=%d battery=%d route=%d%n",
                        agv.id(), agv.pos(), agv.status(), agv.purpose(), agv.taskId(),
                        agv.battery(), agv.routeLength());
            }
            int pending = 0;
            for (var task : simulator.tasks()) {
                if (!task.status().terminal()) {
                    pending++;
                    if (pending <= 12) {
                        System.err.printf("  task %d status=%s agv=%d pick=%s drop=%s%n",
                                task.id(), task.status(), task.agvId(), task.pick(), task.drop());
                    }
                }
            }
            System.err.println("  pending=" + pending);
            System.exit(3);
        }
    }

    private static void runSeeds(Layout layout, Scenario base, int count) {
        int baseSeed = base.seed();
        int failed = 0;
        long totalTicks = 0;
        double totalP95 = 0;
        long startNanos = System.nanoTime();
        for (int i = 0; i < count; i++) {
            int seed = baseSeed + i;
            Scenario scenario = new Scenario(base.name(), base.layout(), base.fleet(), base.battery(),
                    seed, base.maxTick(), base.taskTotal(), base.generator());
            Simulator simulator = new Simulator(layout, scenario, System::nanoTime);
            RunResult result = simulator.run();
            int total = simulator.tasks().size();
            if (result.metrics().completed != total || result.metrics().deadlockCount > 0) {
                failed++;
                System.err.printf("seed=%d FAILED completed=%d/%d ticks=%d deadlock=%d%n",
                        seed, result.metrics().completed, total, result.metrics().ticks,
                        result.metrics().deadlockCount);
            }
            totalTicks += result.metrics().ticks;
            totalP95 += result.metrics().p95Wait;
        }
        double wallSeconds = (System.nanoTime() - startNanos) / 1e9;
        System.out.printf(Locale.ROOT,
                "seeds=%d failed=%d avg_ticks=%.1f avg_p95_wait=%.1f wall=%.1fs%n",
                count, failed, (double) totalTicks / count, totalP95 / count, wallSeconds);
        if (failed > 0) {
            System.exit(3);
        }
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                throw new IllegalArgumentException("无法识别的参数: " + arg);
            }
            String key = arg.substring(2);
            if (key.equals("validate-only") || key.equals("emit-presets") && i + 1 >= args.length) {
                options.put(key, "true");
            } else if (key.equals("emit-presets")) {
                options.put(key, args[++i]);
            } else {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("参数缺少值: " + arg);
                }
                options.put(key, args[++i]);
            }
        }
        return options;
    }

    private static Scenario loadScenario(Map<String, String> options) throws IOException {
        Scenario scenario;
        if (options.containsKey("scenario")) {
            scenario = ScenarioLoader.load(Path.of(options.get("scenario")));
        } else if (options.containsKey("preset")) {
            scenario = preset(options.get("preset"));
        } else {
            throw new IllegalArgumentException("需要 --preset L1|L2|L3 或 --scenario <file>");
        }

        int seed = options.containsKey("seed")
                ? Integer.parseInt(options.get("seed"))
                : scenario.seed();
        int maxTick = options.containsKey("max-tick")
                ? Integer.parseInt(options.get("max-tick"))
                : scenario.maxTick();

        return new Scenario(scenario.name(), scenario.layout(), scenario.fleet(), scenario.battery(),
                seed, maxTick, scenario.taskTotal(), scenario.generator());
    }

    private static Scenario preset(String name) {
        String key = name.toUpperCase(Locale.ROOT);
        int fleet = Layouts.fleetOf(key);
        int taskTotal = switch (key) {
            case "L1" -> 48;
            case "L2" -> 96;
            case "L3" -> 144;
            case "M2" -> 48;
            default -> throw new IllegalArgumentException("未知内置布局: " + name);
        };
        return new Scenario(key, Layouts.byName(key), fleet, 100, 42, 30_000, taskTotal, "wave");
    }

    private static void emitPresets(Path directory) throws IOException {
        Files.createDirectories(directory);
        for (String name : List.of("L1", "L2", "L3", "M2")) {
            Scenario scenario = preset(name);
            Path file = directory.resolve(name + ".yaml");
            Files.writeString(file, YamlWriter.toYaml(scenario));
            System.out.println("wrote " + file.toAbsolutePath());
        }
    }
}
