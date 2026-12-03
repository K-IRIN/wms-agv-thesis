package com.wmssim.kernel.layout;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Edge;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A1–A6 校验。纯函数：输入 LayoutSpec，输出违规列表，不抛异常、不写文件。
 *
 * <p>规则口径见 {@code docs/spec.md} §4；这里只实现，不重新解释。</p>
 */
public final class LayoutValidator {

    public static final double MAX_DENSITY = 0.30;
    public static final double MAX_RING_LOAD = 0.60;

    private LayoutValidator() {
    }

    public static List<Violation> validate(LayoutSpec spec, int fleet) {
        List<Violation> violations = new ArrayList<>();

        if (spec.width() < 3 || spec.height() < 3) {
            violations.add(new Violation("LAYOUT", "宽高至少 3x3，当前 " + spec.width() + "x" + spec.height()));
        }
        if (fleet <= 0) {
            violations.add(new Violation("LAYOUT", "车队规模必须为正，当前 " + fleet));
        }

        Map<Pos, Cell> cells = new LinkedHashMap<>();
        for (Cell cell : spec.cells()) {
            Pos pos = cell.pos();
            if (pos.x() < 0 || pos.x() >= spec.width() || pos.y() < 0 || pos.y() >= spec.height()) {
                violations.add(new Violation("LAYOUT", "格子越界: " + pos));
            }
            Cell previous = cells.put(pos, cell);
            if (previous != null) {
                violations.add(new Violation("LAYOUT", "重复格子: " + pos));
            }
        }

        Set<Edge> edges = new HashSet<>();
        Map<Pos, Integer> outDegree = new HashMap<>();
        Map<Pos, List<Pos>> adjacency = new HashMap<>();
        for (Edge edge : spec.edges()) {
            Cell from = cells.get(edge.from());
            Cell to = cells.get(edge.to());
            if (from == null || to == null) {
                violations.add(new Violation("LAYOUT", "边的端点不存在: " + edge));
                continue;
            }
            if (!from.drivable() || !to.drivable()) {
                violations.add(new Violation("LAYOUT", "边连接了不可行驶格: " + edge));
                continue;
            }
            if (edge.from().equals(edge.to())) {
                violations.add(new Violation("LAYOUT", "自环边: " + edge));
                continue;
            }
            if (!edges.add(edge)) {
                violations.add(new Violation("LAYOUT", "重复边: " + edge));
                continue;
            }
            outDegree.merge(edge.from(), 1, Integer::sum);
            adjacency.computeIfAbsent(edge.from(), key -> new ArrayList<>()).add(edge.to());
        }

        if (cells.values().stream().noneMatch(cell -> cell.kind() == CellKind.DOCK)) {
            violations.add(new Violation("LAYOUT", "至少需要一个月台（DOCK）"));
        }
        if (cells.values().stream().noneMatch(cell -> cell.kind() == CellKind.RING)) {
            violations.add(new Violation("LAYOUT", "至少需要一个环格（RING）"));
        }

        checkReachability(cells, adjacency, violations);
        checkDegree(cells, outDegree, violations);
        checkMergeBuffers(cells, edges, violations);
        checkDockWaiting(cells, edges, violations);
        checkRingTwoCycles(cells, edges, violations);
        checkCapacity(cells, fleet, violations);

        return List.copyOf(violations);
    }

    /** A1：所有可行驶格都能从环路或月台出发到达。 */
    private static void checkReachability(
            Map<Pos, Cell> cells,
            Map<Pos, List<Pos>> adjacency,
            List<Violation> violations) {
        Set<Pos> reached = new HashSet<>();
        Deque<Pos> queue = new ArrayDeque<>();
        for (Cell cell : cells.values()) {
            if (cell.drivable() && (cell.kind() == CellKind.RING || cell.kind() == CellKind.DOCK)) {
                if (reached.add(cell.pos())) {
                    queue.add(cell.pos());
                }
            }
        }
        while (!queue.isEmpty()) {
            Pos current = queue.poll();
            for (Pos next : adjacency.getOrDefault(current, List.of())) {
                if (reached.add(next)) {
                    queue.add(next);
                }
            }
        }
        cells.values().stream()
                .filter(Cell::drivable)
                .filter(cell -> !reached.contains(cell.pos()))
                .sorted(java.util.Comparator.comparing(Cell::pos))
                .forEach(cell -> violations.add(new Violation("A1", "不可达格: " + cell.pos())));
    }

    /** A2：出度下限；只对普通 floor 格要求 ≥2。 */
    private static void checkDegree(
            Map<Pos, Cell> cells,
            Map<Pos, Integer> outDegree,
            List<Violation> violations) {
        cells.values().stream()
                .filter(Cell::drivable)
                .sorted(java.util.Comparator.comparing(Cell::pos))
                .forEach(cell -> {
                    int degree = outDegree.getOrDefault(cell.pos(), 0);
                    if (degree == 0 && !cell.deadEnd()) {
                        violations.add(new Violation("A2", "出度为 0 但未标 dead_end: " + cell.pos()));
                    }
                    boolean ordinaryFloor = cell.kind() == CellKind.FLOOR
                            && !cell.bypass() && !cell.waiting() && !cell.deadEnd();
                    if (ordinaryFloor && degree < 2) {
                        violations.add(new Violation("A2", "普通通行格出度 <2: " + cell.pos()));
                    }
                });
    }

    /** A3：非环格汇入环格前必须有等待位或缓冲标志。 */
    private static void checkMergeBuffers(
            Map<Pos, Cell> cells,
            Set<Edge> edges,
            List<Violation> violations) {
        edges.stream()
                .sorted(java.util.Comparator.comparing(Edge::from).thenComparing(Edge::to))
                .forEach(edge -> {
                    Cell from = cells.get(edge.from());
                    Cell to = cells.get(edge.to());
                    if (from == null || to == null) {
                        return;
                    }
                    if (from.kind() == CellKind.RING || to.kind() != CellKind.RING) {
                        return;
                    }
                    boolean buffered = from.waiting() || from.bypass()
                            || from.kind() == CellKind.DOCK
                            || from.kind() == CellKind.CHARGER
                            || from.kind() == CellKind.PARKING;
                    if (!buffered) {
                        violations.add(new Violation("A3", "无缓冲格直接汇入环: " + edge.from() + " -> " + edge.to()));
                    }
                });
    }

    /** A4：每个月台至少有一个边相连的等待位。 */
    private static void checkDockWaiting(
            Map<Pos, Cell> cells,
            Set<Edge> edges,
            List<Violation> violations) {
        Map<Pos, Boolean> hasWaiting = new HashMap<>();
        for (Edge edge : edges) {
            Cell from = cells.get(edge.from());
            Cell to = cells.get(edge.to());
            if (from == null || to == null) {
                continue;
            }
            if (from.kind() == CellKind.DOCK && to.waiting()) {
                hasWaiting.put(from.pos(), true);
            }
            if (to.kind() == CellKind.DOCK && from.waiting()) {
                hasWaiting.put(to.pos(), true);
            }
        }
        cells.values().stream()
                .filter(cell -> cell.kind() == CellKind.DOCK)
                .sorted(java.util.Comparator.comparing(Cell::pos))
                .filter(cell -> !hasWaiting.getOrDefault(cell.pos(), false))
                .forEach(cell -> violations.add(new Violation("A4", "月台没有等待位: " + cell.pos())));
    }

    /** A5：环格之间不允许双向边。 */
    private static void checkRingTwoCycles(
            Map<Pos, Cell> cells,
            Set<Edge> edges,
            List<Violation> violations) {
        for (Edge edge : edges) {
            Cell from = cells.get(edge.from());
            Cell to = cells.get(edge.to());
            if (from == null || to == null) {
                continue;
            }
            if (from.kind() != CellKind.RING || to.kind() != CellKind.RING) {
                continue;
            }
            if (edge.from().compareTo(edge.to()) > 0) {
                continue;
            }
            if (edges.contains(new Edge(edge.to(), edge.from()))) {
                violations.add(new Violation("A5", "环内双向边: " + edge.from() + " <-> " + edge.to()));
            }
        }
    }

    /** A6：静态密度与环负载。 */
    private static void checkCapacity(
            Map<Pos, Cell> cells,
            int fleet,
            List<Violation> violations) {
        long drivable = cells.values().stream().filter(Cell::drivable).count();
        long ring = cells.values().stream().filter(cell -> cell.kind() == CellKind.RING).count();
        if (drivable == 0) {
            return;
        }
        double density = fleet / (double) drivable;
        if (density > MAX_DENSITY + 1e-9) {
            violations.add(new Violation("A6", String.format(
                    java.util.Locale.ROOT, "车队密度 %.1f%% > %.0f%%", density * 100, MAX_DENSITY * 100)));
        }
        if (ring == 0) {
            return;
        }
        double ringLoad = fleet / (double) ring;
        if (ringLoad > MAX_RING_LOAD + 1e-9) {
            violations.add(new Violation("A6", String.format(
                    java.util.Locale.ROOT, "环负载 %.1f%% > %.0f%%", ringLoad * 100, MAX_RING_LOAD * 100)));
        }
    }
}
