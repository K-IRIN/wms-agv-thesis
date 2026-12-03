package com.wmssim.kernel.traffic;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 时空预约表：顶点按 tick 预约，边按“出发 tick”预约。
 *
 * <p>约定：{@code vertex(p, t)} 表示 tick t 开始时 p 被占用；从 p 到 q 的移动发生在
 * tick t，占用 {@code edge(p, q, t)}，到达 q 的 tick 是 t+1。等待只占顶点，不占边。</p>
 *
 * <p>静止空闲车额外登记在 {@link #idle}：规划时按“永久占位”处理，直到它自己被派单。
 * 这样 A* 不会把路径穿过一辆停着的车，也不需要为每台车预留上万个 tick。</p>
 *
 * <p>本类不做同步；仿真器单线程调用。</p>
 */
public final class ReservationTable {

    private final Layout layout;
    /** key = tick << 20 | cellIndex -> agvId */
    private final Map<Long, Integer> vertices = new HashMap<>();
    private final Map<Long, Integer> edges = new HashMap<>();
    private final Map<Pos, Integer> idle = new HashMap<>();
    private final Map<Integer, List<Long>> vertexByAgv = new HashMap<>();
    private final Map<Integer, List<Long>> edgeByAgv = new HashMap<>();

    public ReservationTable(Layout layout) {
        this.layout = layout;
    }

    public void reserveIdle(int agvId, Pos pos) {
        Integer owner = idle.get(pos);
        if (owner != null && owner != agvId) {
            // 格子已经被别的车占着：不要覆盖，否则两辆车会同时“拥有”它，
            // 规划器就会把别人的车身当成可走格。
            return;
        }
        idle.put(pos, agvId);
        vertices.put(vertexKey(pos, 0), agvId);
    }

    public boolean isIdleCell(Pos pos) {
        return idle.containsKey(pos);
    }

    /** 释放一台车的全部顶点/边/静止占位。 */
    public void release(int agvId) {
        idle.entrySet().removeIf(entry -> entry.getValue() == agvId);
        for (long key : vertexByAgv.getOrDefault(agvId, List.of())) {
            vertices.remove(key);
        }
        for (long key : edgeByAgv.getOrDefault(agvId, List.of())) {
            edges.remove(key);
        }
        vertexByAgv.remove(agvId);
        edgeByAgv.remove(agvId);
    }

    /**
     * 预约一整条路径：路径第 i 个位置在 {@code startTick + i} 被占；
     * 到达终点后再额外占用 {@code dwellTicks} 个 tick（取货/卸货停留）。
     */
    public void reservePath(int agvId, List<Pos> path, int startTick, int dwellTicks) {
        if (path.isEmpty()) {
            throw new IllegalArgumentException("路径不能为空");
        }
        release(agvId);
        List<Long> vertexKeys = new ArrayList<>(path.size() + dwellTicks);
        for (int i = 0; i < path.size(); i++) {
            vertexKeys.add(putVertex(agvId, path.get(i), startTick + i));
        }
        List<Long> edgeKeys = new ArrayList<>();
        for (int i = 0; i + 1 < path.size(); i++) {
            Pos from = path.get(i);
            Pos to = path.get(i + 1);
            if (!from.equals(to)) {
                edgeKeys.add(putEdge(agvId, from, to, startTick + i));
            }
        }
        Pos goal = path.get(path.size() - 1);
        int arrival = startTick + path.size() - 1;
        for (int k = 1; k <= dwellTicks; k++) {
            vertexKeys.add(putVertex(agvId, goal, arrival + k));
        }
        vertexByAgv.put(agvId, vertexKeys);
        edgeByAgv.put(agvId, edgeKeys);
    }

    private long putVertex(int agvId, Pos pos, int tick) {
        long key = vertexKey(pos, tick);
        Integer owner = vertices.get(key);
        if (owner != null && owner != agvId) {
            throw new IllegalStateException("顶点预约冲突: " + pos + " tick=" + tick
                    + " agv " + owner + " / " + agvId);
        }
        vertices.put(key, agvId);
        return key;
    }

    private long putEdge(int agvId, Pos from, Pos to, int tick) {
        long key = edgeKey(from, to, tick);
        Integer owner = edges.get(key);
        if (owner != null && owner != agvId) {
            throw new IllegalStateException("边预约冲突: " + from + "->" + to + " tick=" + tick
                    + " agv " + owner + " / " + agvId);
        }
        edges.put(key, agvId);
        return key;
    }

    /** 该顶点在 tick 是否可被 agvId 使用（自己的预约视为可用）。 */
    public boolean vertexFree(Pos pos, int tick, int agvId) {
        Integer stationary = idle.get(pos);
        if (stationary != null && stationary != agvId) {
            return false;
        }
        Integer owner = vertices.get(vertexKey(pos, tick));
        return owner == null || owner == agvId;
    }

    /** 有向边在出发 tick 是否可走；调用方还要检查反向边以阻止对穿。 */
    public boolean edgeFree(Pos from, Pos to, int tick, int agvId) {
        Integer owner = edges.get(edgeKey(from, to, tick));
        return owner == null || owner == agvId;
    }

    public int vertexOwner(Pos pos, int tick) {
        Integer owner = vertices.get(vertexKey(pos, tick));
        return owner == null ? -1 : owner;
    }

    public long vertexKey(Pos pos, int tick) {
        int index = layout.indexOf(pos);
        if (index < 0) {
            throw new IllegalArgumentException("不可行驶格: " + pos);
        }
        return ((long) tick << 20) | index;
    }

    public long edgeKey(Pos from, Pos to, int tick) {
        int a = layout.indexOf(from);
        int b = layout.indexOf(to);
        if (a < 0 || b < 0) {
            throw new IllegalArgumentException("不可行驶格: " + from + " / " + to);
        }
        return ((long) tick << 40) | ((long) a << 20) | b;
    }
}
