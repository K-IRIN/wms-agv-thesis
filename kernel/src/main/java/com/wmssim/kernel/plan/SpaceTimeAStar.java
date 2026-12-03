package com.wmssim.kernel.plan;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.model.Pos;
import com.wmssim.kernel.traffic.ReservationTable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * 时空 A*：状态是 {@code (格子, tick)}，动作是“等一格”或“沿有向边前进一格”。
 *
 * <p>预约表把其他车的路径当作时空障碍；因此规划出的路径不仅避让当前车，
 * 也避让未来会在同一 tick 到达同一格的车。等待动作允许车辆在格子里等，
 * 这比“遇到冲突就整条路重算”更接近真实交通管制。</p>
 *
 * <p>启发式用曼哈顿距离，可采纳（每 tick 最多移动一格）。所有平局按
 * {@link Pos#ORDER} 和 tick 排序，保证同 seed 同路径。</p>
 */
public final class SpaceTimeAStar {

    private final Layout layout;
    private final ReservationTable reservations;

    public SpaceTimeAStar(Layout layout, ReservationTable reservations) {
        this.layout = layout;
        this.reservations = reservations;
    }

    /**
     * @param startTick  当前 tick（起点在此 tick 已占用）
     * @param deadline   最晚到达 tick
     * @param maxExpanded 最多展开多少状态，防止坏场景把规划拖死
     * @return 含起点的路径（每个相邻元素相差一个 tick，等待表现为重复坐标）；无路返回 null
     */
    public List<Pos> plan(int agvId, Pos start, Pos goal,
                          int startTick, int deadline, int maxExpanded) {
        return plan(agvId, start, goal, startTick, deadline, maxExpanded, java.util.Set.of());
    }

    /**
     * 带“他车当前车身”障碍的规划。
     *
     * <p>预约表偶尔会出现在 {@code tick} 这一行的空洞（例如某车刚完成作业、
     * 还没来得及重新登记）。单看预约表，规划器可能把别人正停着的格子当成空地。
     * {@code blocked} 是这一刻所有其他车的实际位置，任何时刻都不允许进入。</p>
     */
    public List<Pos> plan(int agvId, Pos start, Pos goal,
                          int startTick, int deadline, int maxExpanded,
                          java.util.Set<Pos> blocked) {
        if (!layout.isDrivable(start) || !layout.isDrivable(goal)) {
            return null;
        }
        if (start.equals(goal)) {
            return reservations.vertexFree(start, startTick, agvId) ? List.of(start) : null;
        }
        int startOwner = reservations.vertexOwner(start, startTick);
        if (startOwner != -1 && startOwner != agvId) {
            return null;
        }

        long startKey = key(start, startTick);
        Map<Long, Integer> best = new HashMap<>();
        Map<Long, Long> parent = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(nodeComparator(goal));
        int h0 = heuristic(start, goal);
        best.put(startKey, 0);
        open.add(new Node(start, startTick, 0, h0));

        int expanded = 0;
        while (!open.isEmpty() && expanded < maxExpanded) {
            Node node = open.poll();
            if (node.time() > deadline) {
                continue;
            }
            long nodeKey = key(node.pos(), node.time());
            Integer known = best.get(nodeKey);
            if (known != null && known < node.g()) {
                continue;
            }
            expanded++;
            if (node.pos().equals(goal)) {
                return reconstruct(nodeKey, startKey, parent);
            }

            int nextTime = node.time() + 1;
            if (nextTime <= deadline
                    && reservations.vertexFree(node.pos(), nextTime, agvId)) {
                relax(agvId, node, node.pos(), nextTime, node.g() + 1, goal, best, parent, open);
            }

            for (Pos next : layout.out(node.pos())) {
                if (nextTime > deadline
                        || blocked.contains(next)
                        || reservations.isIdleCell(next)
                        || !reservations.vertexFree(next, nextTime, agvId)
                        || !reservations.edgeFree(node.pos(), next, node.time(), agvId)
                        || !reservations.edgeFree(next, node.pos(), node.time(), agvId)) {
                    continue;
                }
                relax(agvId, node, next, nextTime, node.g() + 1, goal, best, parent, open);
            }
        }
        return null;
    }

    private void relax(int agvId, Node from, Pos pos, int time, int g, Pos goal,
                       Map<Long, Integer> best, Map<Long, Long> parent,
                       PriorityQueue<Node> open) {
        long key = key(pos, time);
        Integer known = best.get(key);
        if (known != null && known <= g) {
            return;
        }
        best.put(key, g);
        parent.put(key, key(from.pos(), from.time()));
        open.add(new Node(pos, time, g, g + heuristic(pos, goal)));
    }

    private List<Pos> reconstruct(long goalKey, long startKey, Map<Long, Long> parent) {
        List<Pos> reversed = new ArrayList<>();
        long cursor = goalKey;
        while (true) {
            reversed.add(posOf(cursor));
            if (cursor == startKey) {
                break;
            }
            Long previous = parent.get(cursor);
            if (previous == null) {
                return null;
            }
            cursor = previous;
        }
        Collections.reverse(reversed);
        return List.copyOf(reversed);
    }

    private long key(Pos pos, int tick) {
        return ((long) tick << 20) | layout.indexOf(pos);
    }

    private Pos posOf(long key) {
        int index = (int) (key & 0xFFFFF);
        return layout.drivableCells().get(index);
    }

    private static int heuristic(Pos from, Pos goal) {
        return Math.abs(from.x() - goal.x()) + Math.abs(from.y() - goal.y());
    }

    private static Comparator<Node> nodeComparator(Pos goal) {
        return Comparator.comparingInt(Node::f)
                .thenComparingInt(node -> heuristic(node.pos(), goal))
                .thenComparing(Node::pos, Pos.ORDER)
                .thenComparingInt(Node::time);
    }

    private record Node(Pos pos, int time, int g, int f) {
    }
}
