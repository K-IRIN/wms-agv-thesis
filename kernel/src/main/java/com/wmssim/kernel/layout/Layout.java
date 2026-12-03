package com.wmssim.kernel.layout;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Pos;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 校验通过后的布局：格子的邻接表 + 只读索引。
 *
 * <p>所有邻接表都按 {@link Pos#ORDER} 排序，保证规划器在相同布局上得到相同路径。</p>
 */
public final class Layout {

    private final LayoutSpec spec;
    private final String hash;
    private final Map<Pos, Cell> cells;
    private final Map<Pos, List<Pos>> out;
    private final Map<Pos, List<Pos>> in;
    private final List<Pos> drivableCells;
    private final List<Pos> ringCells;
    private final List<Pos> dockCells;
    private final List<Pos> chargerCells;
    private final List<Pos> parkingCells;
    private final List<Pos> rackCells;
    private final Map<Pos, Integer> index;

    Layout(LayoutSpec spec, String hash) {
        this.spec = spec;
        this.hash = hash;

        Map<Pos, Cell> cellMap = new LinkedHashMap<>();
        spec.cells().forEach(cell -> cellMap.put(cell.pos(), cell));
        this.cells = Map.copyOf(cellMap);

        Map<Pos, List<Pos>> outMap = new LinkedHashMap<>();
        Map<Pos, List<Pos>> inMap = new LinkedHashMap<>();
        for (Cell cell : spec.cells()) {
            if (cell.drivable()) {
                outMap.put(cell.pos(), new java.util.ArrayList<>());
                inMap.put(cell.pos(), new java.util.ArrayList<>());
            }
        }
        for (var edge : spec.edges()) {
            List<Pos> from = outMap.get(edge.from());
            List<Pos> to = inMap.get(edge.to());
            if (from != null && to != null) {
                from.add(edge.to());
                to.add(edge.from());
            }
        }
        outMap.values().forEach(list -> list.sort(Pos.ORDER));
        inMap.values().forEach(list -> list.sort(Pos.ORDER));
        this.out = freeze(outMap);
        this.in = freeze(inMap);

        this.drivableCells = cells.values().stream()
                .filter(Cell::drivable)
                .map(Cell::pos)
                .sorted(Pos.ORDER)
                .toList();
        Map<Pos, Integer> idx = new LinkedHashMap<>();
        for (int i = 0; i < drivableCells.size(); i++) {
            idx.put(drivableCells.get(i), i);
        }
        this.index = Map.copyOf(idx);
        this.ringCells = byKind(CellKind.RING);
        this.dockCells = byKind(CellKind.DOCK);
        this.chargerCells = byKind(CellKind.CHARGER);
        this.parkingCells = byKind(CellKind.PARKING);
        this.rackCells = byKind(CellKind.RACK);
    }

    private static Map<Pos, List<Pos>> freeze(Map<Pos, List<Pos>> map) {
        Map<Pos, List<Pos>> frozen = new LinkedHashMap<>();
        map.forEach((key, value) -> frozen.put(key, List.copyOf(value)));
        return Map.copyOf(frozen);
    }

    private List<Pos> byKind(CellKind kind) {
        return cells.values().stream()
                .filter(cell -> cell.kind() == kind)
                .map(Cell::pos)
                .sorted(Pos.ORDER)
                .toList();
    }

    public String name() {
        return spec.name();
    }

    public int width() {
        return spec.width();
    }

    public int height() {
        return spec.height();
    }

    public String hash() {
        return hash;
    }

    public LayoutSpec spec() {
        return spec;
    }

    public Cell cell(Pos pos) {
        return cells.get(pos);
    }

    public boolean contains(Pos pos) {
        return cells.containsKey(pos);
    }

    public boolean isDrivable(Pos pos) {
        Cell cell = cells.get(pos);
        return cell != null && cell.drivable();
    }

    public List<Pos> out(Pos pos) {
        return out.getOrDefault(pos, List.of());
    }

    public List<Pos> in(Pos pos) {
        return in.getOrDefault(pos, List.of());
    }

    public Collection<Pos> positions() {
        return cells.keySet();
    }

    public List<Pos> drivableCells() {
        return drivableCells;
    }

    public List<Pos> ringCells() {
        return ringCells;
    }

    public List<Pos> dockCells() {
        return dockCells;
    }

    public List<Pos> chargerCells() {
        return chargerCells;
    }

    public List<Pos> parkingCells() {
        return parkingCells;
    }

    public List<Pos> rackCells() {
        return rackCells;
    }

    public int countDrivable() {
        return drivableCells.size();
    }

    /** 可行驶格在稳定索引中的编号；不可行驶格返回 -1。 */
    public int indexOf(Pos pos) {
        Integer value = index.get(pos);
        return value == null ? -1 : value;
    }

    public int countRing() {
        return ringCells.size();
    }

    /** 与 {@link #out(Pos)} 等价，但语义更清楚。 */
    public List<Pos> neighbours(Pos pos) {
        return out(pos);
    }

    public static Comparator<Pos> positionOrder() {
        return Pos.ORDER;
    }
}
