package com.wmssim.kernel.sim;

import com.wmssim.kernel.model.Pos;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** 一台车的运行时状态。路由是"剩余步骤"，不含当前格。 */
public final class Agv {

    public enum Purpose {
        NONE,
        TASK,
        CHARGE,
        RELOCATE
    }

    private final int id;
    private Pos pos;
    private int battery;
    private AgvStatus status = AgvStatus.IDLE;
    private Purpose purpose = Purpose.NONE;
    private int taskId = -1;
    private boolean loaded;
    private int workTicks;
    private Pos chargeTarget;
    private Pos destination;
    private int blockedTicks;
    private int nextPlanTick;
    /** 每移动两格扣 1% 电；用里程计保持“同 seed 同轨迹”。 */
    private int odometer;
    private final Deque<Pos> route = new ArrayDeque<>();

    public Agv(int id, Pos start, int battery) {
        this.id = id;
        this.pos = start;
        this.battery = battery;
    }

    public int id() {
        return id;
    }

    public Pos pos() {
        return pos;
    }

    public void moveTo(Pos next) {
        this.pos = next;
    }

    public int battery() {
        return battery;
    }

    public void setBattery(int battery) {
        this.battery = Math.max(0, Math.min(100, battery));
    }

    public void drain(int amount) {
        setBattery(battery - amount);
    }

    /** 记录一次移动；每两次移动返回 true，表示本格应扣 1% 电。 */
    public boolean tickOdometer() {
        odometer++;
        return odometer % 2 == 0;
    }

    public AgvStatus status() {
        return status;
    }

    public void setStatus(AgvStatus status) {
        this.status = status;
    }

    public Purpose purpose() {
        return purpose;
    }

    public void setPurpose(Purpose purpose) {
        this.purpose = purpose;
    }

    public int taskId() {
        return taskId;
    }

    public void setTaskId(int taskId) {
        this.taskId = taskId;
    }

    public boolean loaded() {
        return loaded;
    }

    public void setLoaded(boolean loaded) {
        this.loaded = loaded;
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

    public Pos chargeTarget() {
        return chargeTarget;
    }

    public void setChargeTarget(Pos chargeTarget) {
        this.chargeTarget = chargeTarget;
    }

    public Pos destination() {
        return destination;
    }

    public void setDestination(Pos destination) {
        this.destination = destination;
    }

    public int blockedTicks() {
        return blockedTicks;
    }

    public void setBlockedTicks(int blockedTicks) {
        this.blockedTicks = blockedTicks;
    }

    public void markBlocked() {
        blockedTicks++;
    }

    public int nextPlanTick() {
        return nextPlanTick;
    }

    public void setNextPlanTick(int nextPlanTick) {
        this.nextPlanTick = nextPlanTick;
    }

    public void setRoute(List<Pos> path) {
        route.clear();
        if (path != null) {
            for (int i = 1; i < path.size(); i++) {
                route.addLast(path.get(i));
            }
        }
    }

    public Pos nextStep() {
        return route.peekFirst();
    }

    /** 路线首格就是当前格：表示 A* 插入的“原地等一格”。 */
    public boolean hasWaitStep() {
        return !route.isEmpty() && route.peekFirst().equals(pos);
    }

    /** 收尾卡死时跳过计划内等待，直接尝试下一格真实移动。 */
    public void skipWaitStep() {
        if (route.size() > 1) {
            route.pollFirst();
        }
    }

    public void advance() {
        route.pollFirst();
    }

    public boolean hasRoute() {
        return !route.isEmpty();
    }

    public void clearRoute() {
        route.clear();
    }

    public int routeLength() {
        return route.size();
    }

    public List<Pos> remainingRoute() {
        return List.copyOf(route);
    }

    public void resetTask() {
        taskId = -1;
        loaded = false;
        workTicks = 0;
        purpose = Purpose.NONE;
        destination = null;
        blockedTicks = 0;
        nextPlanTick = 0;
        clearRoute();
    }
}
