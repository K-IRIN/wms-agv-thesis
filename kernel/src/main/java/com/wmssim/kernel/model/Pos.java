package com.wmssim.kernel.model;

import java.util.Comparator;

/**
 * 栅格坐标。x 向右，y 向下（与前端 Canvas 一致）。
 *
 * <p>坐标只表示格子，不携带任何运行时状态，因此可以直接作为 map 的 key。</p>
 */
public record Pos(int x, int y) implements Comparable<Pos> {

    public static final Comparator<Pos> ORDER =
            Comparator.comparingInt(Pos::y).thenComparingInt(Pos::x);

    @Override
    public int compareTo(Pos other) {
        return ORDER.compare(this, other);
    }

    public Pos plus(int dx, int dy) {
        return new Pos(x + dx, y + dy);
    }
}
