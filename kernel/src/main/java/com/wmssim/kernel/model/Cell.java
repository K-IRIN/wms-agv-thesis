package com.wmssim.kernel.model;

/**
 * 一个布局格子。
 *
 * @param deadEnd 终端格（允许出度为 0）
 * @param bypass  显式允许出度为 1 的通行/缓冲格
 * @param waiting 月台等待位
 */
public record Cell(Pos pos, CellKind kind, boolean deadEnd, boolean bypass, boolean waiting) {

    public static Cell of(Pos pos, CellKind kind) {
        return new Cell(pos, kind, false, false, false);
    }

    public boolean drivable() {
        return kind.drivable();
    }

    public Cell withFlags(boolean deadEnd, boolean bypass, boolean waiting) {
        return new Cell(pos, kind, deadEnd, bypass, waiting);
    }

    public Cell withKind(CellKind newKind) {
        return new Cell(pos, newKind, deadEnd, bypass, waiting);
    }
}
