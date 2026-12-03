package com.wmssim.kernel.sim;

import com.wmssim.kernel.model.Pos;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一个搬运任务。状态迁移只允许走 {@code docs/spec.md} §2 的白名单。
 *
 * <p>所有 tick 都是逻辑 tick，不读墙钟。</p>
 */
public final class Task {

    private static final Map<TaskStatus, Set<TaskStatus>> ALLOWED = allowedTransitions();

    private final int id;
    private final Pos pick;
    private final Pos drop;
    private int createdTick;
    private boolean released;

    private TaskStatus status = TaskStatus.PENDING;
    private int agvId = -1;
    private int pickStartTick = -1;
    private int dropTick = -1;
    private int doneTick = -1;
    private int workTicks;

    public Task(int id, Pos pick, Pos drop, int createdTick) {
        this.id = id;
        this.pick = pick;
        this.drop = drop;
        this.createdTick = createdTick;
    }

    private static Map<TaskStatus, Set<TaskStatus>> allowedTransitions() {
        Map<TaskStatus, Set<TaskStatus>> map = new EnumMap<>(TaskStatus.class);
        map.put(TaskStatus.PENDING, EnumSet.of(TaskStatus.TO_PICK, TaskStatus.CANCELLED));
        map.put(TaskStatus.TO_PICK, EnumSet.of(TaskStatus.PICKING, TaskStatus.CANCELLED));
        map.put(TaskStatus.PICKING, EnumSet.of(TaskStatus.TO_DROP, TaskStatus.CANCELLED));
        map.put(TaskStatus.TO_DROP, EnumSet.of(TaskStatus.DROPPING, TaskStatus.CANCELLED));
        map.put(TaskStatus.DROPPING, EnumSet.of(TaskStatus.RETURNING, TaskStatus.CANCELLED));
        map.put(TaskStatus.RETURNING, EnumSet.of(TaskStatus.DONE, TaskStatus.CANCELLED));
        map.put(TaskStatus.DONE, EnumSet.noneOf(TaskStatus.class));
        map.put(TaskStatus.CANCELLED, EnumSet.noneOf(TaskStatus.class));
        return map;
    }

    public boolean canTransitionTo(TaskStatus next) {
        return ALLOWED.get(status).contains(next);
    }

    public void transitionTo(TaskStatus next, int tick) {
        if (!canTransitionTo(next)) {
            throw new IllegalStateException(
                    "非法任务迁移: task " + id + " " + status + " -> " + next + " @tick " + tick);
        }
        status = next;
        if (next == TaskStatus.PICKING) {
            pickStartTick = tick;
        }
        if (next == TaskStatus.DONE) {
            dropTick = tick;
            doneTick = tick;
        }
    }

    public void assignTo(int agvId, int tick) {
        if (!released) {
            throw new IllegalStateException("任务尚未释放: task " + id);
        }
        if (status != TaskStatus.PENDING) {
            throw new IllegalStateException("只有 PENDING 任务能分配: task " + id + " 当前 " + status);
        }
        this.agvId = agvId;
        transitionTo(TaskStatus.TO_PICK, tick);
    }

    /** 进入在途窗口，created_tick 取释放 tick。 */
    public void release(int tick) {
        if (!released) {
            released = true;
            createdTick = tick;
        }
    }

    public boolean released() {
        return released;
    }

    public int id() {
        return id;
    }

    public Pos pick() {
        return pick;
    }

    public Pos drop() {
        return drop;
    }

    public int createdTick() {
        return createdTick;
    }

    public TaskStatus status() {
        return status;
    }

    public int agvId() {
        return agvId;
    }

    public int pickStartTick() {
        return pickStartTick;
    }

    public int dropTick() {
        return dropTick;
    }

    public int doneTick() {
        return doneTick;
    }

    public int waitTicks() {
        return pickStartTick < 0 ? -1 : pickStartTick - createdTick;
    }

    public int workTicks() {
        return workTicks;
    }

    public void setWorkTicks(int workTicks) {
        this.workTicks = workTicks;
    }

    public void tickWork() {
        if (workTicks > 0) {
            workTicks--;
        }
    }

    /** 便于测试和日报：不依赖任何外部状态。 */
    public List<Object> snapshot() {
        return List.of(id, pick, drop, status.code(), agvId, createdTick, pickStartTick, dropTick, doneTick);
    }
}
