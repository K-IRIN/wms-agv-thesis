package com.wmssim.kernel.plan;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * P1 的最短路：BFS。
 *
 * <p>只沿显式有向边走；邻居按 {@link Pos#ORDER} 排序，因此同一布局 + 同一对起终点
 * 永远得到同一条路径。找不到路径返回 {@code null}，调用方必须处理。</p>
 */
public final class BfsPathfinder {

    private final Layout layout;

    public BfsPathfinder(Layout layout) {
        this.layout = layout;
    }

    public List<Pos> path(Pos from, Pos to) {
        if (!layout.isDrivable(from) || !layout.isDrivable(to)) {
            return null;
        }
        if (from.equals(to)) {
            return List.of(from);
        }

        Map<Pos, Pos> previous = new HashMap<>();
        Deque<Pos> queue = new ArrayDeque<>();
        previous.put(from, null);
        queue.add(from);

        while (!queue.isEmpty()) {
            Pos current = queue.poll();
            if (current.equals(to)) {
                break;
            }
            for (Pos next : layout.neighbours(current)) {
                if (!previous.containsKey(next)) {
                    previous.put(next, current);
                    queue.add(next);
                }
            }
        }

        if (!previous.containsKey(to)) {
            return null;
        }

        List<Pos> reversed = new ArrayList<>();
        Pos cursor = to;
        while (cursor != null) {
            reversed.add(cursor);
            cursor = previous.get(cursor);
        }
        List<Pos> path = new ArrayList<>(reversed.size());
        for (int i = reversed.size() - 1; i >= 0; i--) {
            path.add(reversed.get(i));
        }
        return List.copyOf(path);
    }

    public int distance(Pos from, Pos to) {
        List<Pos> path = path(from, to);
        return path == null ? -1 : path.size() - 1;
    }

    public Layout layout() {
        return layout;
    }
}
