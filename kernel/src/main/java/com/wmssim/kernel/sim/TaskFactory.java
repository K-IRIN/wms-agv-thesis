package com.wmssim.kernel.sim;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayList;
import java.util.List;

/**
 * 任务生成：取货点是货架相邻的可行驶格，放货点是月台。
 *
 * <p>偶数号出库（货架 → 月台），奇数号入库（月台 → 货架），两个一对共用同一货架。
 * 任务全部在 tick 0 创建（wave 模式）。</p>
 */
public final class TaskFactory {

    private TaskFactory() {
    }

    public static List<Task> create(Layout layout, int total, int seed) {
        List<Pos> pickCells = new ArrayList<>();
        for (Pos rack : layout.rackCells()) {
            Pos pick = adjacentDrivable(layout, rack);
            if (pick != null) {
                pickCells.add(pick);
            }
        }
        if (pickCells.isEmpty()) {
            throw new IllegalStateException("布局中没有货架相邻的可行驶格，无法生成任务");
        }
        List<Pos> docks = layout.dockCells();
        if (docks.isEmpty()) {
            throw new IllegalStateException("布局中没有月台，无法生成任务");
        }

        Rng rng = new Rng(seed);
        int offset = pickCells.size() > 1 ? rng.nextInt(pickCells.size()) : 0;
        List<Task> tasks = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            int rackIndex = (offset + i / 2) % pickCells.size();
            Pos rackPick = pickCells.get(rackIndex);
            Pos dock = docks.get((i / 2) % docks.size());
            boolean outbound = i % 2 == 0;
            Pos pick = outbound ? rackPick : dock;
            Pos drop = outbound ? dock : rackPick;
            tasks.add(new Task(i + 1, pick, drop, 0));
        }
        return List.copyOf(tasks);
    }

    private static Pos adjacentDrivable(Layout layout, Pos rack) {
        List<Pos> candidates = List.of(
                new Pos(rack.x(), rack.y() - 1),
                new Pos(rack.x(), rack.y() + 1),
                new Pos(rack.x() - 1, rack.y()),
                new Pos(rack.x() + 1, rack.y()));
        for (Pos candidate : candidates) {
            if (layout.isDrivable(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}
