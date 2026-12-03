package com.wmssim.kernel.layout;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Edge;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 三个内置布局 L1/L2/L3 的生成器。
 *
 * <p>几何是"双环 + 径向联络 + 单双向车道"：</p>
 * <ul>
 *   <li>外环顺时针，内环顺时针，环内是货架区；</li>
 *   <li>顶部三条径向入口、右侧/左侧/底部三条内环出口；</li>
 *   <li>y=0 月台车道向东，y=H-1 停车/充电车道向东；</li>
 *   <li>所有单出度通行格显式标 bypass，月台前显式标 waiting。</li>
 * </ul>
 *
 * <p>生成结果必须过 A1–A6；单测会逐个校验。</p>
 */
public final class Layouts {

    private Layouts() {
    }

    public static LayoutSpec l1() {
        return build("L1", 20, 12, 6);
    }

    public static LayoutSpec l2() {
        return build("L2", 30, 16, 10);
    }

    public static LayoutSpec l3() {
        return build("L3", 40, 20, 14);
    }

    /**
     * M2 验收布局：与 L3 同尺寸，但 24 台车。
     *
     * <p>24 车 / 48 单是 THESIS §8.1 的 M2 验收门槛；停车位扩到 24 个，
     * 充电桩按 {@code fleet / 4} 取 6 个，避免与停车位重叠。</p>
     */
    public static LayoutSpec m2() {
        return build("M2", 40, 20, 24);
    }

    public static LayoutSpec build(String name, int width, int height, int fleet) {
        Builder builder = new Builder();

        builder.ring(1, 1, width - 2, height - 2);
        builder.ring(4, 4, width - 5, height - 5);

        for (int y = 5; y <= height - 6; y++) {
            for (int x = 5; x <= width - 6; x++) {
                builder.cell(x, y, CellKind.RACK, false, false, false);
            }
        }

        Set<Integer> radialX = new LinkedHashSet<>(List.of(5, width / 2, width - 5));
        for (int x : radialX) {
            builder.floor(x, 2, true, false, false);
            builder.floor(x, 3, true, false, false);
            builder.edge(x, 1, x, 2);
            builder.edge(x, 2, x, 3);
            builder.edge(x, 3, x, 4);
        }

        int rightExitY = 6;
        builder.floor(width - 4, rightExitY, true, false, false);
        builder.floor(width - 3, rightExitY, true, false, false);
        builder.edge(width - 5, rightExitY, width - 4, rightExitY);
        builder.edge(width - 4, rightExitY, width - 3, rightExitY);
        builder.edge(width - 3, rightExitY, width - 2, rightExitY);

        int leftExitY = 5;
        builder.floor(3, leftExitY, true, false, false);
        builder.floor(2, leftExitY, true, false, false);
        builder.edge(4, leftExitY, 3, leftExitY);
        builder.edge(3, leftExitY, 2, leftExitY);
        builder.edge(2, leftExitY, 1, leftExitY);

        int bottomEntryX = width / 2;
        builder.floor(bottomEntryX, height - 3, true, false, false);
        builder.floor(bottomEntryX, height - 4, true, false, false);
        builder.edge(bottomEntryX, height - 2, bottomEntryX, height - 3);
        builder.edge(bottomEntryX, height - 3, bottomEntryX, height - 4);
        builder.edge(bottomEntryX, height - 4, bottomEntryX, height - 5);

        int bottomExitX = width / 2 + 1;
        builder.floor(bottomExitX, height - 4, true, false, false);
        builder.floor(bottomExitX, height - 3, true, false, false);
        builder.edge(bottomExitX, height - 5, bottomExitX, height - 4);
        builder.edge(bottomExitX, height - 4, bottomExitX, height - 3);
        builder.edge(bottomExitX, height - 3, bottomExitX, height - 2);

        // 月台车道 y=0：入口在左，向东，三座月台，每座月台前一个 waiting。
        for (int x = 1; x <= width - 2; x++) {
            builder.floor(x, 0, true, false, false);
        }
        builder.edge(1, 1, 1, 0);
        for (int x = 1; x < width - 2; x++) {
            builder.edge(x, 0, x + 1, 0);
        }
        builder.edge(width - 2, 0, width - 2, 1);

        // 月台数量按 7.1：L1/L2 两座，L3 三座。
        List<Integer> dockXs = fleet >= 14
                ? List.of(5, width / 2, width - 5)
                : List.of(5, width - 5);
        for (int dockX : dockXs) {
            builder.cell(dockX, 0, CellKind.DOCK, false, false, false);
            builder.floor(dockX - 1, 0, true, true, false);
            builder.edge(dockX - 1, 0, dockX, 0);
            builder.edge(dockX, 0, dockX, 1);
        }

        // 停车/充电车道 y=H-1：入口在右，向西；停车位靠左，充电桩靠右并各有一条
        // 与下方外环直连的边。这样从月台出口（右上）下来就能就近充电，不必横穿整条车道。
        for (int x = 1; x <= width - 2; x++) {
            builder.floor(x, height - 1, true, false, false);
        }
        builder.edge(width - 2, height - 2, width - 2, height - 1);
        for (int x = width - 2; x >= 2; x--) {
            builder.edge(x, height - 1, x - 1, height - 1);
        }
        builder.edge(1, height - 1, 1, height - 2);

        for (int i = 0; i < fleet; i++) {
            int parkingX = 8 + i;
            if (parkingX > width - 2) {
                break;
            }
            builder.cell(parkingX, height - 1, CellKind.PARKING, false, false, false);
            // 每个停车位独立直连下方外环，避免“最里面那台不出来，外面的全堵死”。
            builder.edge(parkingX, height - 2, parkingX, height - 1);
            builder.edge(parkingX, height - 1, parkingX, height - 2);
        }

        int chargerCount = switch (fleet) {
            case 6 -> 2;
            case 10 -> 4;
            case 14 -> 6;
            default -> Math.max(2, fleet / 4);
        };
        for (int i = 0; i < chargerCount; i++) {
            int chargerX = width - 3 - i;
            builder.cell(chargerX, height - 1, CellKind.CHARGER, false, true, false);
            builder.edge(chargerX, height - 2, chargerX, height - 1);
            builder.edge(chargerX, height - 1, chargerX, height - 2);
        }

        return new LayoutSpec(name, width, height,
                List.copyOf(builder.cells.values()), List.copyOf(builder.edges));
    }

    private static final class Builder {
        private final Map<Pos, Cell> cells = new LinkedHashMap<>();
        private final Set<Edge> edges = new LinkedHashSet<>();

        void cell(int x, int y, CellKind kind, boolean deadEnd, boolean bypass, boolean waiting) {
            cells.put(new Pos(x, y), new Cell(new Pos(x, y), kind, deadEnd, bypass, waiting));
        }

        void floor(int x, int y, boolean bypass, boolean waiting, boolean deadEnd) {
            cell(x, y, CellKind.FLOOR, deadEnd, bypass, waiting);
        }

        void edge(int fromX, int fromY, int toX, int toY) {
            edges.add(new Edge(new Pos(fromX, fromY), new Pos(toX, toY)));
        }

        void ring(int x1, int y1, int x2, int y2) {
            for (int x = x1; x < x2; x++) {
                cell(x, y1, CellKind.RING, false, false, false);
                edge(x, y1, x + 1, y1);
            }
            for (int y = y1; y < y2; y++) {
                cell(x2, y, CellKind.RING, false, false, false);
                edge(x2, y, x2, y + 1);
            }
            for (int x = x2; x > x1; x--) {
                cell(x, y2, CellKind.RING, false, false, false);
                edge(x, y2, x - 1, y2);
            }
            for (int y = y2; y > y1; y--) {
                cell(x1, y, CellKind.RING, false, false, false);
                edge(x1, y, x1, y - 1);
            }
        }
    }

    /** 供 CLI 按名字取内置布局。 */
    public static LayoutSpec byName(String name) {
        return switch (name.toUpperCase(java.util.Locale.ROOT)) {
            case "L1" -> l1();
            case "L2" -> l2();
            case "L3" -> l3();
            case "M2" -> m2();
            default -> throw new IllegalArgumentException("未知内置布局: " + name);
        };
    }

    /** 内置布局对应的车队规模。 */
    public static int fleetOf(String name) {
        return switch (name.toUpperCase(java.util.Locale.ROOT)) {
            case "L1" -> 6;
            case "L2" -> 10;
            case "L3" -> 14;
            case "M2" -> 24;
            default -> throw new IllegalArgumentException("未知内置布局: " + name);
        };
    }

    /** 仅用于生成器调试：返回所有格子坐标。 */
    public static List<Pos> positions(LayoutSpec spec) {
        List<Pos> positions = new ArrayList<>();
        spec.cells().forEach(cell -> positions.add(cell.pos()));
        return positions;
    }
}
