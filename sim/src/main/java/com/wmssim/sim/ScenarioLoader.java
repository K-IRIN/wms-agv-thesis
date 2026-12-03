package com.wmssim.sim;

import com.wmssim.kernel.layout.LayoutSpec;
import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Edge;
import com.wmssim.kernel.model.Pos;
import com.wmssim.kernel.sim.Scenario;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

/**
 * YAML → Scenario。解析放在 sim 模块，kernel 保持零 IO。
 */
public final class ScenarioLoader {

    private ScenarioLoader() {
    }

    public static Scenario load(Path file) throws IOException {
        Object document;
        try (InputStream input = Files.newInputStream(file)) {
            document = new Yaml().load(input);
        }
        if (!(document instanceof Map<?, ?> root)) {
            throw new IllegalArgumentException("场景文件顶层必须是 map: " + file);
        }

        String name = string(root, "name");
        int width = integer(root, "width");
        int height = integer(root, "height");

        List<Cell> cells = new ArrayList<>();
        for (Object item : list(root, "cells")) {
            if (!(item instanceof Map<?, ?> cellMap)) {
                throw new IllegalArgumentException("cells 的每一项必须是 map");
            }
            int x = integer(cellMap, "x");
            int y = integer(cellMap, "y");
            CellKind kind = CellKind.valueOf(string(cellMap, "kind").toUpperCase(Locale.ROOT));
            boolean deadEnd = bool(cellMap, "dead_end");
            boolean bypass = bool(cellMap, "bypass");
            boolean waiting = bool(cellMap, "waiting");
            cells.add(new Cell(new Pos(x, y), kind, deadEnd, bypass, waiting));
        }

        List<Edge> edges = new ArrayList<>();
        for (Object item : list(root, "edges")) {
            if (!(item instanceof List<?> numbers) || numbers.size() != 4) {
                throw new IllegalArgumentException("edges 的每一项必须是 [fromX, fromY, toX, toY]");
            }
            edges.add(new Edge(
                    new Pos(number(numbers.get(0)), number(numbers.get(1))),
                    new Pos(number(numbers.get(2)), number(numbers.get(3)))));
        }

        Map<?, ?> fleet = map(root, "fleet");
        int count = integer(fleet, "count");
        int battery = integer(fleet, "battery");

        Map<?, ?> tasks = map(root, "tasks");
        String generator = string(tasks, "generator");
        int total = integer(tasks, "total");

        int seed = integer(root, "seed");
        int maxTick = root.containsKey("max_tick") ? integer(root, "max_tick") : 30_000;

        return new Scenario(name, new LayoutSpec(name, width, height, cells, edges),
                count, battery, seed, maxTick, total, generator);
    }

    private static List<?> list(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("字段 " + key + " 必须是列表");
        }
        return list;
    }

    private static Map<?, ?> map(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof Map<?, ?> nested)) {
            throw new IllegalArgumentException("字段 " + key + " 必须是 map");
        }
        return nested;
    }

    private static String string(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            throw new IllegalArgumentException("缺少字段 " + key);
        }
        return String.valueOf(value);
    }

    private static int integer(Map<?, ?> map, String key) {
        return number(map.get(key));
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalArgumentException("需要整数，实际是: " + value);
    }

    private static boolean bool(Map<?, ?> map, String key) {
        Object value = map.get(key);
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }
}
