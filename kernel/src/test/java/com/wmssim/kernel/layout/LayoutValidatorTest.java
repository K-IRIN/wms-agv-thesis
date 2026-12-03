package com.wmssim.kernel.layout;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Edge;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LayoutValidatorTest {

    @Test
    void presetsPassAllRules() {
        assertTrue(LayoutValidator.validate(Layouts.l1(), 6).isEmpty());
        assertTrue(LayoutValidator.validate(Layouts.l2(), 10).isEmpty());
        assertTrue(LayoutValidator.validate(Layouts.l3(), 14).isEmpty());
    }

    @Test
    void a1DetectsUnreachableCell() {
        LayoutSpec spec = Layouts.l1();
        List<Cell> cells = new ArrayList<>(spec.cells());
        cells.add(new Cell(new Pos(0, 0), CellKind.FLOOR, true, false, false));
        LayoutSpec mutated = new LayoutSpec(spec.name(), spec.width(), spec.height(), cells, spec.edges());
        assertHasRule(mutated, 6, "A1");
    }

    @Test
    void a2RejectsOrdinaryFloorWithSingleExit() {
        LayoutSpec spec = Layouts.l1();
        Cell target = spec.cells().stream()
                .filter(cell -> cell.kind() == CellKind.FLOOR)
                .filter(cell -> !cell.deadEnd())
                .filter(cell -> outDegree(spec, cell.pos()) >= 1)
                .findFirst()
                .orElseThrow();
        Set<Edge> kept = new LinkedHashSet<>();
        boolean first = true;
        for (Edge edge : spec.edges()) {
            if (edge.from().equals(target.pos())) {
                if (first) {
                    kept.add(edge);
                    first = false;
                }
            } else {
                kept.add(edge);
            }
        }
        List<Cell> cells = spec.cells().stream()
                .map(cell -> cell.pos().equals(target.pos())
                        ? cell.withFlags(false, false, false)
                        : cell)
                .toList();
        LayoutSpec mutated = new LayoutSpec(spec.name(), spec.width(), spec.height(), cells, List.copyOf(kept));
        assertHasRule(mutated, 6, "A2");
    }

    @Test
    void a3RejectsUnbufferedMergeIntoRing() {
        LayoutSpec spec = Layouts.l1();
        Edge target = spec.edges().stream()
                .filter(edge -> cellOf(spec, edge.from()).kind() == CellKind.FLOOR)
                .filter(edge -> cellOf(spec, edge.to()).kind() == CellKind.RING)
                .filter(edge -> {
                    Cell from = cellOf(spec, edge.from());
                    return from.bypass() || from.waiting();
                })
                .findFirst()
                .orElseThrow();
        List<Cell> cells = spec.cells().stream()
                .map(cell -> cell.pos().equals(target.from())
                        ? cell.withFlags(cell.deadEnd(), false, false)
                        : cell)
                .toList();
        LayoutSpec mutated = new LayoutSpec(spec.name(), spec.width(), spec.height(), cells, spec.edges());
        assertHasRule(mutated, 6, "A3");
    }

    @Test
    void a4RequiresWaitingBufferForEveryDock() {
        LayoutSpec spec = Layouts.l1();
        Cell dock = spec.cells().stream()
                .filter(cell -> cell.kind() == CellKind.DOCK)
                .findFirst()
                .orElseThrow();
        Pos waiting = spec.edges().stream()
                .filter(edge -> edge.from().equals(dock.pos()) || edge.to().equals(dock.pos()))
                .map(edge -> edge.from().equals(dock.pos()) ? edge.to() : edge.from())
                .filter(pos -> cellOf(spec, pos).waiting())
                .findFirst()
                .orElseThrow();
        List<Cell> cells = spec.cells().stream()
                .map(cell -> cell.pos().equals(waiting) ? cell.withFlags(false, false, false) : cell)
                .toList();
        LayoutSpec mutated = new LayoutSpec(spec.name(), spec.width(), spec.height(), cells, spec.edges());
        assertHasRule(mutated, 6, "A4");
    }

    @Test
    void a5RejectsTwoWayRingEdge() {
        LayoutSpec spec = Layouts.l1();
        Edge forward = spec.edges().stream()
                .filter(edge -> cellOf(spec, edge.from()).kind() == CellKind.RING)
                .filter(edge -> cellOf(spec, edge.to()).kind() == CellKind.RING)
                .filter(edge -> !spec.edges().contains(new Edge(edge.to(), edge.from())))
                .findFirst()
                .orElseThrow();
        List<Edge> edges = new ArrayList<>(spec.edges());
        edges.add(new Edge(forward.to(), forward.from()));
        LayoutSpec mutated = new LayoutSpec(spec.name(), spec.width(), spec.height(), spec.cells(), edges);
        assertHasRule(mutated, 6, "A5");
    }

    @Test
    void a6RejectsOverDenseFleet() {
        assertHasRule(Layouts.l1(), 500, "A6");
    }

    @Test
    void compilerThrowsWithRuleDetails() {
        LayoutSpec invalid = new LayoutSpec("bad", 4, 4, List.of(), List.of());
        assertThrows(LayoutException.class, () -> LayoutCompiler.compile(invalid, 1));
    }

    private static void assertHasRule(LayoutSpec spec, int fleet, String rule) {
        List<Violation> violations = LayoutValidator.validate(spec, fleet);
        assertTrue(violations.stream().anyMatch(v -> v.rule().equals(rule)),
                () -> "期望出现 " + rule + "，实际 " + violations);
    }

    private static int outDegree(LayoutSpec spec, Pos from) {
        return (int) spec.edges().stream().filter(edge -> edge.from().equals(from)).count();
    }

    private static Cell cellOf(LayoutSpec spec, Pos pos) {
        return spec.cells().stream()
                .filter(cell -> cell.pos().equals(pos))
                .findFirst()
                .orElseThrow(() -> new AssertionError("格子不存在: " + pos));
    }
}
