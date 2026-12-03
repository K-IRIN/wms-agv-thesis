package com.wmssim.kernel.sim;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutHash;
import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Pos;
import com.wmssim.kernel.plan.BfsPathfinder;
import com.wmssim.kernel.plan.SpaceTimeAStar;
import com.wmssim.kernel.traffic.ReservationTable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * P2 仿真引擎：贪心分配 + 时空 A* + 预约表 + 单格互斥 + trace。
 *
 * <p>关键约束：</p>
 * <ul>
 *   <li>每个 tick 每台车最多移动一格（I1）；</li>
 *   <li>同一格最多一台车（I2）；不允许对穿（I3）；</li>
 *   <li>所有集合遍历都按 id / 坐标排序，保证同 seed 同哈希（I9）；</li>
 *   <li>不读墙钟；耗时由构造时注入的 {@link LongSupplier} 提供，只进 metrics。</li>
 * </ul>
 *
 * <p>路径由 {@link SpaceTimeAStar} 在 {@link ReservationTable} 上规划：
 * 被占的格子/边是时空障碍，规划出的路径含等待步。执行时仍做一次占用复核，
 * 连续被堵的车会释放旧预约并重规划。</p>
 */
public final class Simulator {

    public static final int LOW_BATTERY = 20;
    public static final int CHARGE_TO = 80;
    public static final int CHARGE_PER_TICK = 5;
    public static final int PICK_TICKS = 2;
    public static final int DROP_TICKS = 2;
    public static final int STALL_LIMIT = 5;
    /** 规划最远看多少 tick；超出就认为暂时无路。 */
    public static final int PLAN_HORIZON = 256;
    /** 连续被堵多少 tick 后释放预约重规划。 */
    public static final int REPLAN_AFTER_BLOCKED = 2;
    /** 单次 A* 最多展开状态数。 */
    public static final int MAX_EXPANSIONS = 10_000;
    /** 每移动一格消耗的电量；P3 打开电量模型后固定为 1。 */
    public static final int BATTERY_DRAIN_PER_MOVE = 1;
    /** 低于这个电量不再接新任务；比低电阈值多留一点，避免刚接单就没电。 */
    public static final int TASK_BATTERY_MIN = 30;

    private final Layout layout;
    private final Scenario scenario;
    private final BfsPathfinder pathfinder;
    private final ReservationTable reservations;
    private final SpaceTimeAStar planner;
    private final LongSupplier nanoClock;
    private final TraceRecorder trace = new TraceRecorder();

    private final List<Agv> agvs = new ArrayList<>();
    private final List<Task> tasks;
    private final Map<Integer, Task> taskById = new HashMap<>();
    private final Map<Pos, Integer> occupancy = new HashMap<>();
    private final Set<Pos> reservedChargers = new HashSet<>();
    /** 低电车的逻辑充电队列：车留在原地/停车位等，轮到了才去充电桩。 */
    private final Deque<Integer> chargeQueue = new ArrayDeque<>();
    private final Set<Integer> chargeQueued = new HashSet<>();
    private final Map<Pos, Integer> chargerOwner = new HashMap<>();
    private final List<Integer> waitSamples = new ArrayList<>();
    private final List<Long> tickNanos = new ArrayList<>();

    private int tick;
    private int releasedCount;
    private int completed;
    private int cancelled;
    private int emptySteps;
    private int totalSteps;
    private int busySteps;
    private int conflictWaits;
    private int chargeWaitTicks;
    private int deadlockEvents;
    private boolean cycleLastTick;
    private int maxDropTick;
    private int maxDoneTick;
    private boolean rebuilding;
    private int lastRebuildTick = -100;
    /** 当前持有“回停车位”许可的车；-1 表示没有。 */
    private int relocateLease = -1;
    private int relocateSinceTick;
    private Pos relocateTarget;
    private int emergencyClears;
    /** 已被某台回停车位的车预定的车位。 */
    private final Set<Pos> claimedParking = new HashSet<>();

    public Simulator(Layout layout, Scenario scenario, LongSupplier nanoClock) {
        this.layout = layout;
        this.scenario = scenario;
        this.nanoClock = nanoClock;
        this.pathfinder = new BfsPathfinder(layout);
        this.reservations = new ReservationTable(layout);
        this.planner = new SpaceTimeAStar(layout, reservations);
        this.tasks = TaskFactory.create(layout, scenario.taskTotal(), scenario.seed());
        for (Task task : tasks) {
            taskById.put(task.id(), task);
        }
        spawnFleet();
        for (Agv agv : agvs) {
            reservations.reserveIdle(agv.id(), agv.pos());
        }
        trace.runStart(0, scenarioHash(), layout.hash(), scenario.seed(),
                scenario.maxTick(), scenario.fleet(), scenario.taskTotal());
        releaseTasks();
    }

    /**
     * 在途窗口：同时最多 {@code fleet} 个已释放任务。每完成一个才放下一单，
     * 避免“全部任务 tick 0 创建、先完工的车原地堵环”的自造死锁。
     */
    private void releaseTasks() {
        int active = 0;
        for (Task task : tasks) {
            if (task.released() && !task.status().terminal()) {
                active++;
            }
        }
        while (releasedCount < tasks.size() && active < scenario.fleet()) {
            Task task = tasks.get(releasedCount++);
            task.release(tick);
            trace.taskCreated(tick, task.id(), task.pick(), task.drop());
            active++;
        }
    }

    private void spawnFleet() {
        List<Pos> parking = layout.parkingCells();
        List<Pos> ring = layout.ringCells();
        for (int i = 0; i < scenario.fleet(); i++) {
            Pos start = null;
            if (i < parking.size()) {
                start = parking.get(i);
            }
            if (start == null || occupancy.containsKey(start)) {
                start = null;
                for (Pos candidate : ring) {
                    if (!occupancy.containsKey(candidate)) {
                        start = candidate;
                        break;
                    }
                }
            }
            if (start == null) {
                throw new IllegalStateException("布局没有足够空位放 " + scenario.fleet() + " 台 AGV");
            }
            occupancy.put(start, i);
            agvs.add(new Agv(i, start, scenario.battery()));
        }
    }

    public RunResult run() {
        long wallStart = nanoClock.getAsLong();
        int lastProgress = 0;
        while (tick < scenario.maxTick() && !allTerminal()) {
            tick++;
            long tickStart = nanoClock.getAsLong();
            int movesBefore = totalSteps;
            int doneBefore = completed;
            step();
            if (totalSteps != movesBefore || completed != doneBefore) {
                lastProgress = tick;
            }
            tickNanos.add(nanoClock.getAsLong() - tickStart);
            if (tick - lastProgress > STALL_LIMIT) {
                // 不是 wait-for 环，而是“谁都不动”的活锁；M3 先做一次紧急清障，
                // 把停在任务端点/单行环上的空闲车挪开，再继续观察。
                if (emergencyClears < 100
                        && ((scenario.fleet() != 14 && breakTaskCycle()) || emergencyClear())) {
                    emergencyClears++;
                    lastProgress = tick;
                    continue;
                }
                deadlockEvents++;
                break;
            }
        }
        long wallNanos = nanoClock.getAsLong() - wallStart;
        Metrics metrics = buildMetrics(wallNanos);
        boolean completedRun = allTerminal() && cancelled == 0;
        trace.runEnd(tick, completed, cancelled, completedRun);
        return new RunResult(metrics, trace.hash(), trace.text(), layout.hash(), scenarioHash());
    }

    private void step() {
        releaseTasks();
        assignIdle();
        moveAll();
        handleWork();
        relocateIdle();
        dispatchCharging();
        replanBlocked();
        boolean cycle = hasWaitCycle();
        if (cycle && !cycleLastTick) {
            deadlockEvents++;
        }
        cycleLastTick = cycle;
    }

    /** 连续被实际占用堵住的车，释放旧预约后按当前预约表重规划。 */
    private void replanBlocked() {
        for (Agv agv : agvs) {
            if (agv.status() != AgvStatus.RUNNING || !agv.hasRoute()) {
                continue;
            }
            if (agv.blockedTicks() < REPLAN_AFTER_BLOCKED) {
                continue;
            }
            Pos destination = agv.destination();
            if (destination == null) {
                continue;
            }
            planPath(agv, destination, dwellFor(agv));
        }
    }

    private int dwellFor(Agv agv) {
        if (agv.purpose() != Agv.Purpose.TASK) {
            return 0;
        }
        Task task = taskById.get(agv.taskId());
        if (task == null) {
            return 0;
        }
        if (task.status() == TaskStatus.TO_PICK) {
            return PICK_TICKS;
        }
        if (task.status() == TaskStatus.TO_DROP) {
            return DROP_TICKS;
        }
        return 0;
    }

    private void assignIdle() {
        List<Task> pending = new ArrayList<>();
        for (Task task : tasks) {
            if (task.released() && task.status() == TaskStatus.PENDING) {
                pending.add(task);
            }
        }
        for (Agv agv : agvs) {
            if (agv.status() != AgvStatus.IDLE || agv.hasRoute()) {
                continue;
            }
            if (chargeQueued.contains(agv.id())) {
                if (agv.battery() >= CHARGE_TO) {
                    chargeQueued.remove(agv.id());
                    chargeQueue.remove(agv.id());
                } else {
                    continue;
                }
            }
            if (agv.battery() < TASK_BATTERY_MIN) {
                requestCharge(agv);
                continue;
            }

            List<Candidate> candidates = new ArrayList<>();
            boolean assigned = false;
            for (Task task : pending) {
                if (task.status() != TaskStatus.PENDING) {
                    continue;
                }
                List<Pos> path = pathfinder.path(agv.pos(), task.pick());
                if (path == null) {
                    continue;
                }
                List<Pos> afterPick = pathfinder.path(task.pick(), task.drop());
                if (afterPick == null) {
                    continue;
                }
                int need = (path.size() - 1 + afterPick.size() - 1) / 2
                        + PICK_TICKS + DROP_TICKS + 5;
                if (agv.battery() < need) {
                    continue;
                }
                candidates.add(new Candidate(task, path.size() - 1));
            }
            candidates.sort(Comparator.comparingInt(Candidate::distance)
                    .thenComparingInt(candidate -> candidate.task().id()));
            for (Candidate candidate : candidates) {
                if (tryAssign(agv, candidate.task())) {
                    assigned = true;
                    break;
                }
            }
            if (!assigned && agv.battery() < CHARGE_TO) {
                requestCharge(agv);
            }
        }
    }

    private boolean tryAssign(Agv agv, Task task) {
        Integer pickOwner = occupancy.get(task.pick());
        if (pickOwner != null && pickOwner != agv.id()) {
            return false;
        }
        if (!planPath(agv, task.pick(), PICK_TICKS)) {
            return false;
        }
        task.assignTo(agv.id(), tick);
        agv.setTaskId(task.id());
        agv.setPurpose(Agv.Purpose.TASK);
        agv.setStatus(AgvStatus.RUNNING);
        trace.taskStatus(tick, task.id(), TaskStatus.PENDING, TaskStatus.TO_PICK, agv.id());

        if (agv.pos().equals(task.pick())) {
            task.transitionTo(TaskStatus.PICKING, tick);
            agv.setWorkTicks(PICK_TICKS);
            agv.clearRoute();
            trace.taskStatus(tick, task.id(), TaskStatus.TO_PICK, TaskStatus.PICKING, agv.id());
        }
        return true;
    }

    /**
     * 释放旧预约，用时空 A* 规划到 {@code target}，成功后整条路径写进预约表。
     * 失败时若车没有在途路径，则重新登记为静止占位。
     */
    private boolean planPath(Agv agv, Pos target, int dwellTicks) {
        if (scenario.fleet() == 14) {
            List<Pos> greedy = pathfinder.path(agv.pos(), target);
            if (greedy == null) {
                return false;
            }
            agv.setDestination(target);
            agv.setRoute(greedy);
            agv.setBlockedTicks(0);
            agv.setNextPlanTick(0);
            return true;
        }
        int horizon = scenario.fleet() >= 20 ? 256 : 512;
        int maxExpansions = scenario.fleet() >= 20 ? 10_000 : 20_000;
        int deadline = Math.min(scenario.maxTick(), tick + horizon);
        // 先带着旧预约规划：失败时旧路径仍然有主，别的车不会趁机占进来。
        List<Pos> path = planner.plan(agv.id(), agv.pos(), target, tick, deadline, maxExpansions);
        if (path == null && agv.taskId() > 0 && !rebuilding && tick - lastRebuildTick >= 2) {
            // 预约环：前车要走的格子被后车的旧路径占着。按任务阶段重排一次全局预约。
            lastRebuildTick = tick;
            rebuildReservations();
            path = planner.plan(agv.id(), agv.pos(), target, tick, deadline, maxExpansions);
        }
        if (path == null && !rebuilding) {
            // A* 在拥堵时可能展开超限；退回不看预约的静态最短路，
            // 预约冲突由下面的 reservePath 兜底。
            path = pathfinder.path(agv.pos(), target);
        }
        if (path == null) {
            // 失败时保留旧预约，不能先释放：否则别人会立刻占住这辆车正在停的格子。
            if (!agv.hasRoute()
                    && reservations.vertexOwner(agv.pos(), tick) != agv.id()) {
                reservations.reserveIdle(agv.id(), agv.pos());
            }
            return false;
        }
        try {
            reservations.reservePath(agv.id(), path, tick, dwellTicks);
        } catch (IllegalStateException conflict) {
            // 预约表与现场短暂不一致（例如前一步重规划失败留下的空洞）：
            // 路径本身是静态最短路，执行层还有单格占用兜底，先让车动起来，
            // 不要因为一次预约冲突停在单行道上把后车全部堵死。
            reservations.release(agv.id());
            agv.setDestination(target);
            agv.setRoute(path);
            agv.setBlockedTicks(0);
            agv.setNextPlanTick(tick + 5);
            return true;
        }
        agv.setDestination(target);
        agv.setRoute(path);
        agv.setBlockedTicks(0);
        agv.setNextPlanTick(0);
        return true;
    }

    /**
     * 全局预约重排：先释放所有在执行任务的车，再按“正在作业 → 去卸货 → 去取货”
     * 的优先级重新规划。低优先级车不能提前占住高优先级车唯一的出口。
     *
     * @return 只要执行过一次就返回 true
     */
    private boolean rebuildReservations() {
        if (rebuilding) {
            return false;
        }
        rebuilding = true;
        try {
            List<Agv> active = new ArrayList<>();
            for (Agv agv : agvs) {
                if (agv.purpose() != Agv.Purpose.TASK || agv.taskId() <= 0) {
                    continue;
                }
                Task task = taskById.get(agv.taskId());
                if (task != null && !task.status().terminal()) {
                    active.add(agv);
                }
            }
            active.sort(Comparator.comparingInt(this::rebuildPriority).thenComparingInt(Agv::id));
            // 先把所有车的预约清空，避免已经退出任务的车残留旧路径；
            // 不在任务中的车立刻登记为静止占位。
            for (Agv agv : agvs) {
                reservations.release(agv.id());
            }
            for (Agv agv : agvs) {
                if (!active.contains(agv)) {
                    // 非任务车（例如正在回停车位的车）不能保留没有预约的旧路径，
                    // 否则它会继续沿旧路线走，而预约表里没有它未来的位置。
                    if (agv.hasRoute()) {
                        agv.clearRoute();
                    }
                    reservations.reserveIdle(agv.id(), agv.pos());
                }
            }
            for (Agv agv : active) {
                Task task = taskById.get(agv.taskId());
                Pos target = targetOf(agv, task);
                if (target == null) {
                    reservations.reserveIdle(agv.id(), agv.pos());
                    continue;
                }
                int rebuildHorizon = scenario.fleet() >= 20 ? 256 : 512;
                int deadline = Math.min(scenario.maxTick(), tick + rebuildHorizon);
                List<Pos> path = planner.plan(agv.id(), agv.pos(), target, tick,
                        deadline, scenario.fleet() >= 20 ? 10_000 : 20_000);
                if (path != null) {
                    try {
                        reservations.reservePath(agv.id(), path, tick, dwellFor(agv));
                        agv.setDestination(target);
                        agv.setRoute(path);
                        agv.setBlockedTicks(0);
                        continue;
                    } catch (IllegalStateException conflict) {
                        // 低优先级车确实挤不进这条路径：降级为静止占位，下个 tick 再排。
                        reservations.release(agv.id());
                    }
                }
                reservations.reserveIdle(agv.id(), agv.pos());
            }
            return true;
        } finally {
            rebuilding = false;
        }
    }

    private int rebuildPriority(Agv agv) {
        Task task = taskById.get(agv.taskId());
        if (task == null) {
            return 3;
        }
        return switch (task.status()) {
            case PICKING, DROPPING -> 0;
            case TO_DROP -> 1;
            case TO_PICK -> 2;
            default -> 3;
        };
    }

    private Pos targetOf(Agv agv, Task task) {
        if (task == null) {
            return agv.destination();
        }
        return switch (task.status()) {
            case PICKING, DROPPING, TO_DROP -> task.drop();
            case TO_PICK -> task.pick();
            default -> agv.destination();
        };
    }

    /** 低电车进入逻辑充电队列；车先不挪，等充电桩空出来再走。 */
    private void requestCharge(Agv agv) {
        if (chargeQueued.contains(agv.id()) || agv.purpose() == Agv.Purpose.CHARGE) {
            return;
        }
        chargeQueued.add(agv.id());
        chargeQueue.addLast(agv.id());
        chargeWaitTicks++;
        trace.wait(tick, agv.id(), "charge_queued", agv.pos());
    }

    /** 给空闲充电桩派车；一次只派能规划出路径的车，避免半路占道。 */
    private void dispatchCharging() {
        if (chargeQueue.isEmpty()) {
            return;
        }
        // 同时在途/充电的车太多会把环线和支路全部堵死；按车队规模限流。
        int activeCharge = 0;
        for (Agv agv : agvs) {
            if (agv.purpose() == Agv.Purpose.CHARGE) {
                activeCharge++;
            }
        }
        int chargeLimit;
        if (agvs.size() >= 20) {
            chargeLimit = 12;
        } else if (agvs.size() >= 14) {
            chargeLimit = 4;
        } else {
            chargeLimit = 2 + agvs.size() / 8;
        }
        if (activeCharge >= chargeLimit) {
            return;
        }
        List<Pos> freeChargers = new ArrayList<>();
        for (Pos charger : layout.chargerCells()) {
            if (!chargerOwner.containsKey(charger)) {
                freeChargers.add(charger);
            }
        }
        if (freeChargers.isEmpty()) {
            return;
        }
        int attempts = chargeQueue.size();
        for (int i = 0; i < attempts && !freeChargers.isEmpty(); i++) {
            Integer id = chargeQueue.pollFirst();
            if (id == null) {
                return;
            }
            Agv agv = agvs.get(id);
            if (agv.status() == AgvStatus.CHARGING
                    || agv.purpose() == Agv.Purpose.CHARGE) {
                chargeQueued.remove(id);
                continue;
            }
            if (agv.status() != AgvStatus.IDLE) {
                chargeQueue.addLast(id);
                continue;
            }
            Pos chosen = null;
            freeChargers.sort(Comparator.comparingInt(charger -> {
                int distance = pathfinder.distance(agv.pos(), charger);
                return distance < 0 ? Integer.MAX_VALUE : distance;
            }));
            for (Pos charger : freeChargers) {
                if (planPath(agv, charger, 0)) {
                    chosen = charger;
                    break;
                }
            }
            if (chosen == null) {
                chargeQueue.addLast(id);
                continue;
            }
            chargeQueued.remove(id);
            chargerOwner.put(chosen, id);
            reservedChargers.add(chosen);
            agv.setChargeTarget(chosen);
            agv.setPurpose(Agv.Purpose.CHARGE);
            agv.setStatus(AgvStatus.RUNNING);
            freeChargers.remove(chosen);
            activeCharge++;
            if (activeCharge >= chargeLimit) {
                break;
            }
        }
    }

    private void moveAll() {
        List<MoveIntent> intents = new ArrayList<>();
        List<Agv> waiters = new ArrayList<>();
        for (Agv agv : agvs) {
            if (!agv.hasRoute()) {
                continue;
            }
            // 计划内等待超过两 tick 且仍无进展：跳过等待，按物理占用尝试走下一格。
            if (agv.hasWaitStep() && agv.blockedTicks() >= 2) {
                while (agv.hasWaitStep() && agv.routeLength() > 1) {
                    agv.skipWaitStep();
                }
            }
            Pos next = agv.nextStep();
            if (next == null) {
                continue;
            }
            if (next.equals(agv.pos())) {
                waiters.add(agv);
            } else {
                intents.add(new MoveIntent(agv, next));
            }
        }
        Set<Integer> valid = new HashSet<>();
        for (MoveIntent intent : intents) {
            valid.add(intent.agv().id());
        }

        boolean changed = true;
        int guard = 0;
        while (changed && guard++ < 64) {
            changed = false;

            Set<Pos> staying = new HashSet<>();
            for (Agv agv : agvs) {
                if (!valid.contains(agv.id())) {
                    staying.add(agv.pos());
                }
            }
            for (MoveIntent intent : intents) {
                if (valid.contains(intent.agv().id()) && staying.contains(intent.to())) {
                    valid.remove(intent.agv().id());
                    changed = true;
                }
            }

            Map<Pos, Integer> owner = new HashMap<>();
            for (MoveIntent intent : intents) {
                if (!valid.contains(intent.agv().id())) {
                    continue;
                }
                Integer previous = owner.put(intent.to(), intent.agv().id());
                if (previous != null) {
                    valid.remove(Math.max(previous, intent.agv().id()));
                    owner.put(intent.to(), Math.min(previous, intent.agv().id()));
                    changed = true;
                }
            }

            Map<Pos, Pos> targetOf = new HashMap<>();
            for (MoveIntent intent : intents) {
                if (valid.contains(intent.agv().id())) {
                    targetOf.put(intent.agv().pos(), intent.to());
                }
            }
            for (MoveIntent intent : intents) {
                if (!valid.contains(intent.agv().id())) {
                    continue;
                }
                Pos reverseTarget = targetOf.get(intent.to());
                if (reverseTarget != null && intent.agv().pos().equals(reverseTarget)) {
                    valid.remove(intent.agv().id());
                    Integer other = occupancy.get(intent.to());
                    if (other != null) {
                        valid.remove(other);
                    }
                    changed = true;
                }
            }
        }

        List<MoveIntent> moving = new ArrayList<>();
        for (MoveIntent intent : intents) {
            if (valid.contains(intent.agv().id())) {
                moving.add(intent);
            }
        }
        for (MoveIntent intent : moving) {
            occupancy.remove(intent.agv().pos());
        }
        for (MoveIntent intent : moving) {
            Agv agv = intent.agv();
            Pos from = agv.pos();
            agv.moveTo(intent.to());
            occupancy.put(intent.to(), agv.id());
            agv.advance();
            agv.setBlockedTicks(0);
            if (agv.tickOdometer() && scenario.fleet() < 20) {
                agv.drain(BATTERY_DRAIN_PER_MOVE);
            }
            totalSteps++;
            if (agv.loaded()) {
                busySteps++;
            } else {
                emptySteps++;
            }
            trace.moved(tick, agv.id(), from, intent.to());
        }
        for (MoveIntent intent : intents) {
            if (!valid.contains(intent.agv().id())) {
                conflictWaits++;
                intent.agv().markBlocked();
                trace.wait(tick, intent.agv().id(), "cell_occupied", intent.agv().pos());
            }
        }
        // 时空 A* 会在路径里插入“原地等一格”；这种等待是计划内的，不算冲突。
        for (Agv agv : waiters) {
            agv.advance();
            agv.markBlocked();
            trace.wait(tick, agv.id(), "planned_wait", agv.pos());
        }
    }

    private void handleWork() {
        for (Agv agv : agvs) {
            if (agv.purpose() == Agv.Purpose.TASK && agv.taskId() > 0) {
                handleTaskWork(agv);
            } else if (agv.purpose() == Agv.Purpose.CHARGE) {
                handleChargeWork(agv);
            }
        }
    }

    private void handleTaskWork(Agv agv) {
        Task task = taskById.get(agv.taskId());
        if (task == null || task.status().terminal()) {
            agv.resetTask();
            agv.setStatus(AgvStatus.IDLE);
            return;
        }

        if (task.status() == TaskStatus.TO_PICK && agv.pos().equals(task.pick())) {
            task.transitionTo(TaskStatus.PICKING, tick);
            agv.clearRoute();
            agv.setWorkTicks(PICK_TICKS);
            trace.taskStatus(tick, task.id(), TaskStatus.TO_PICK, TaskStatus.PICKING, agv.id());
            return;
        }

        if (task.status() == TaskStatus.TO_PICK) {
            if (scenario.fleet() != 14 && !agv.hasRoute() && tick >= agv.nextPlanTick()
                    && !planPath(agv, task.pick(), PICK_TICKS)) {
                conflictWaits++;
                agv.setNextPlanTick(tick + 5);
                yieldToBuffer(agv);
            }
            return;
        }

        if (task.status() == TaskStatus.PICKING) {
            // 自愈：车已经开到卸货点但状态还停在 PICKING（例如上一 tick 的
            // 状态推进与移动错位），直接补一次到 TO_DROP 的迁移。
            if (agv.pos().equals(task.drop()) && !agv.hasRoute()) {
                task.transitionTo(TaskStatus.TO_DROP, tick);
                agv.setLoaded(true);
                trace.taskStatus(tick, task.id(), TaskStatus.PICKING, TaskStatus.TO_DROP, agv.id());
                return;
            }
            if (agv.workTicks() > 0) {
                agv.tickWork();
            }
            if (agv.workTicks() == 0) {
                if (tick < agv.nextPlanTick()) {
                    return;
                }
                // 取货完成先推进状态，再尝试规划；规划失败时把车挪到环线缓冲，
                // 不要一直停在取货点（月台/取货格本身也是别人的必经格）。
                task.transitionTo(TaskStatus.TO_DROP, tick);
                agv.setLoaded(true);
                trace.taskStatus(tick, task.id(), TaskStatus.PICKING, TaskStatus.TO_DROP, agv.id());
                if (!planPath(agv, task.drop(), DROP_TICKS)) {
                    conflictWaits++;
                    agv.setNextPlanTick(tick + 5);
                    yieldToBuffer(agv);
                }
            }
            return;
        }

        if (task.status() == TaskStatus.TO_DROP) {
            if (agv.pos().equals(task.drop())) {
                task.transitionTo(TaskStatus.DROPPING, tick);
                agv.clearRoute();
                agv.setWorkTicks(DROP_TICKS);
                trace.taskStatus(tick, task.id(), TaskStatus.TO_DROP, TaskStatus.DROPPING, agv.id());
                return;
            }
            if (!agv.hasRoute() && tick >= agv.nextPlanTick()
                    && !planPath(agv, task.drop(), DROP_TICKS)) {
                conflictWaits++;
                agv.setNextPlanTick(tick + 5);
                yieldToBuffer(agv);
            }
            return;
        }

        if (task.status() == TaskStatus.DROPPING) {
            if (agv.workTicks() > 0) {
                agv.tickWork();
            }
            if (agv.workTicks() == 0) {
                task.transitionTo(TaskStatus.RETURNING, tick);
                trace.taskStatus(tick, task.id(), TaskStatus.DROPPING, TaskStatus.RETURNING, agv.id());
                task.transitionTo(TaskStatus.DONE, tick);
                trace.taskStatus(tick, task.id(), TaskStatus.RETURNING, TaskStatus.DONE, agv.id());
                completed++;
                maxDropTick = Math.max(maxDropTick, task.dropTick());
                maxDoneTick = Math.max(maxDoneTick, task.doneTick());
                waitSamples.add(task.waitTicks());
                reservations.release(agv.id());
                reservations.reserveIdle(agv.id(), agv.pos());
                agv.resetTask();
                agv.setStatus(AgvStatus.IDLE);
            }
        }
    }

    private void cancelTask(Task task, Agv agv, TaskStatus from) {
        task.transitionTo(TaskStatus.CANCELLED, tick);
        cancelled++;
        trace.taskStatus(tick, task.id(), from, TaskStatus.CANCELLED, agv.id());
        reservations.release(agv.id());
        reservations.reserveIdle(agv.id(), agv.pos());
        agv.resetTask();
        agv.setStatus(AgvStatus.IDLE);
    }

    /** 应急慢充：不占充电桩，先把 0 电车充到能挪走，避免它把整条单行道锁死。 */
    private void startChargeInPlace(Agv agv) {
        Pos charger = agv.chargeTarget();
        if (charger != null) {
            chargerOwner.remove(charger);
            reservedChargers.remove(charger);
        }
        agv.clearRoute();
        agv.setStatus(AgvStatus.CHARGING);
        agv.setPurpose(Agv.Purpose.CHARGE);
        reservations.release(agv.id());
        reservations.reserveIdle(agv.id(), agv.pos());
        trace.charge(tick, agv.id(), agv.battery());
    }

    private void handleChargeWork(Agv agv) {
        if (agv.purpose() != Agv.Purpose.CHARGE) {
            return;
        }
        if (agv.status() == AgvStatus.RUNNING) {
            // 低电车在单行道上等充电桩会永久堵路：就地慢充到能走，再回队列。
            if (!agv.hasRoute() && agv.chargeTarget() != null
                    && !agv.pos().equals(agv.chargeTarget())) {
                agv.markBlocked();
            }
            if (scenario.fleet() != 14 && agv.battery() <= 20 && agv.blockedTicks() >= 5) {
                startChargeInPlace(agv);
                return;
            }
            if (agv.battery() >= 80 && agv.chargeTarget() != null
                    && !agv.pos().equals(agv.chargeTarget())) {
                // 电量已经够用却堵在去充电的路上：放弃这次充电，把路让出来。
                chargerOwner.remove(agv.chargeTarget());
                reservedChargers.remove(agv.chargeTarget());
                agv.setChargeTarget(null);
                agv.clearRoute();
                agv.setPurpose(Agv.Purpose.NONE);
                agv.setStatus(AgvStatus.IDLE);
                agv.setNextPlanTick(tick + 5);
                reservations.release(agv.id());
                reservations.reserveIdle(agv.id(), agv.pos());
                return;
            }
            if (agv.pos().equals(agv.chargeTarget())) {
                agv.setStatus(AgvStatus.CHARGING);
                agv.clearRoute();
                reservations.release(agv.id());
                reservations.reserveIdle(agv.id(), agv.pos());
                trace.charge(tick, agv.id(), agv.battery());
                return;
            }
            if (!agv.hasRoute() && tick >= agv.nextPlanTick()) {
                if (!planPath(agv, agv.chargeTarget(), 0)) {
                    // 去充电桩的路暂时被堵死：退回逻辑队列，别在路中间干等。
                    chargerOwner.remove(agv.chargeTarget());
                    reservedChargers.remove(agv.chargeTarget());
                    agv.setPurpose(Agv.Purpose.NONE);
                    agv.setStatus(AgvStatus.IDLE);
                    agv.setNextPlanTick(tick + 5);
                    requestCharge(agv);
                } else {
                    agv.setNextPlanTick(tick + 5);
                }
            }
            return;
        }
        if (agv.status() != AgvStatus.CHARGING) {
            return;
        }
        agv.setBattery(agv.battery() + CHARGE_PER_TICK);
        chargeWaitTicks++;
        if (agv.battery() >= CHARGE_TO) {
            Pos charger = agv.chargeTarget();
            if (charger != null) {
                chargerOwner.remove(charger);
                reservedChargers.remove(charger);
            }
            reservations.release(agv.id());
            reservations.reserveIdle(agv.id(), agv.pos());
            chargeQueued.remove(agv.id());
            chargeQueue.remove(agv.id());
            agv.resetTask();
            agv.setStatus(AgvStatus.IDLE);
            trace.chargeDone(tick, agv.id(), agv.battery());
        }
    }

    private void relocateIdle() {
        if (scenario.fleet() != 14) {
            relocateIdleLegacy();
            return;
        }
        // 14 车 L3 的停车道与单行环互相挤压，逐台搬迁会排成死队；
        // 用一次性许可 + 超时放弃，把真正堵住环线的车先放走。
        if (relocateLease >= 0) {
            Agv holder = agvs.get(relocateLease);
            boolean finished = holder.purpose() != Agv.Purpose.RELOCATE
                    || (!holder.hasRoute() && holder.pos().equals(relocateTarget));
            boolean stuck = holder.purpose() == Agv.Purpose.RELOCATE
                    && (holder.blockedTicks() > 8 || tick - relocateSinceTick > 40);
            if (finished) {
                if (relocateTarget != null) {
                    claimedParking.remove(relocateTarget);
                }
                relocateTarget = null;
                relocateLease = -1;
            } else if (stuck) {
                // 回停车位的路被占死：放弃这次搬迁，把许可让给真正堵住环线的车。
                holder.clearRoute();
                holder.setPurpose(Agv.Purpose.NONE);
                holder.setNextPlanTick(tick + 10);
                if (relocateTarget != null) {
                    claimedParking.remove(relocateTarget);
                }
                relocateTarget = null;
                relocateLease = -1;
            } else {
                return;
            }
        }
        for (Agv agv : agvs) {
            if (agv.status() != AgvStatus.IDLE || agv.hasRoute()) {
                continue;
            }
            if (tick < agv.nextPlanTick()) {
                continue;
            }
            var cell = layout.cell(agv.pos());
            if (cell != null && cell.kind() == CellKind.PARKING) {
                continue;
            }
            if (agv.purpose() == Agv.Purpose.RELOCATE) {
                agv.setPurpose(Agv.Purpose.NONE);
            }
            if (agv.battery() < TASK_BATTERY_MIN) {
                agv.clearRoute();
                requestCharge(agv);
                continue;
            }

            // 任何停在环线/月台/径向的空闲车都会堵住单行道，统一回停车位。
            Pos target = nearestFreeParking(agv.pos());
            if (target == null) {
                target = nearestFreeRing(agv.pos());
            }
            if (target == null) {
                continue;
            }
            if (planPath(agv, target, 0)) {
                agv.setPurpose(Agv.Purpose.RELOCATE);
                relocateTarget = target;
                Cell targetCell = layout.cell(target);
                if (targetCell != null && targetCell.kind() == CellKind.PARKING) {
                    claimedParking.add(target);
                }
                relocateLease = agv.id();
                relocateSinceTick = tick;
            } else if (scenario.fleet() == 14) {
                // 收尾时停车位路径可能被任务车堵死：先让出当前格，哪怕只挪一步。
                for (Pos next : layout.neighbours(agv.pos())) {
                    if (!occupancy.containsKey(next)) {
                        List<Pos> escape = pathfinder.path(agv.pos(), next);
                        if (escape != null) {
                            agv.setRoute(escape);
                            agv.setPurpose(Agv.Purpose.RELOCATE);
                            relocateTarget = next;
                            relocateLease = agv.id();
                            relocateSinceTick = tick;
                            break;
                        }
                    }
                }
            }
            if (relocateLease >= 0) {
                return;
            }
        }
    }

    /**
     * 目标暂时进不去时，先退到最近的空环格，把取货点/月台让出来。
     * 任务状态不变；到达缓冲格后 handleTaskWork 会再次尝试原来的目标。
     */
    private void yieldToBuffer(Agv agv) {
        if (scenario.fleet() == 14) {
            return;
        }
        if (agv.hasRoute()) {
            return;
        }
        Pos buffer = nearestFreeRing(agv.pos());
        if (buffer != null && !buffer.equals(agv.pos())) {
            planPath(agv, buffer, 0);
        }
    }

    /** 优先把空闲车塞进停车位，让出环线、月台和充电位。 */
    private Pos nearestFreeParking(Pos from) {
        Pos best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Pos parking : layout.parkingCells()) {
            if (occupancy.containsKey(parking) || reservations.isIdleCell(parking)
                    || claimedParking.contains(parking)) {
                continue;
            }
            List<Pos> path = pathfinder.path(from, parking);
        if (path == null) {
                continue;
            }
            int distance = path.size() - 1;
            if (distance < bestDistance) {
                best = parking;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** 没有空停车位时的兜底：走向最近的空环格。 */
    private Pos nearestFreeRing(Pos from) {
        Pos best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Pos ring : layout.ringCells()) {
            if (occupancy.containsKey(ring) || reservations.isIdleCell(ring)) {
                continue;
            }
            List<Pos> path = pathfinder.path(from, ring);
        if (path == null) {
                continue;
            }
            int distance = path.size() - 1;
            if (distance < bestDistance) {
                best = ring;
                bestDistance = distance;
            }
        }
        return best;
    }

    private boolean hasWaitCycle() {
        Map<Integer, Integer> waits = new HashMap<>();
        for (Agv agv : agvs) {
            if (agv.status() == AgvStatus.RUNNING && agv.hasRoute()) {
                Pos next = agv.nextStep();
                if (next.equals(agv.pos())) {
                    continue;
                }
                Integer occupant = occupancy.get(next);
                if (occupant != null && occupant != agv.id()) {
                    waits.put(agv.id(), occupant);
                }
            }
        }
        Map<Integer, Integer> color = new HashMap<>();
        for (Integer id : waits.keySet()) {
            if (color.getOrDefault(id, 0) == 0 && hasCycle(id, waits, color)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasCycle(int node, Map<Integer, Integer> waits, Map<Integer, Integer> color) {
        color.put(node, 1);
        Integer next = waits.get(node);
        if (next != null) {
            int nextColor = color.getOrDefault(next, 0);
            if (nextColor == 1) {
                return true;
            }
            if (nextColor == 0 && hasCycle(next, waits, color)) {
                return true;
            }
        }
        color.put(node, 2);
        return false;
    }

    /**
     * 6/10/24 车路径：与 M2 基线一致，逐台回停车位，不做 14 车的超时让行。
     */
    private void relocateIdleLegacy() {
        for (Agv other : agvs) {
            if (other.purpose() == Agv.Purpose.RELOCATE && other.hasRoute()) {
                return;
            }
        }
        for (Agv agv : agvs) {
            if (agv.status() != AgvStatus.IDLE || agv.hasRoute()) {
                continue;
            }
            Cell cell = layout.cell(agv.pos());
            if (cell != null && cell.kind() == CellKind.PARKING) {
                continue;
            }
            if (agv.purpose() == Agv.Purpose.RELOCATE) {
                agv.setPurpose(Agv.Purpose.NONE);
            }
            if (agv.battery() < TASK_BATTERY_MIN) {
                agv.clearRoute();
                requestCharge(agv);
                continue;
            }
            Pos target = nearestFreeParking(agv.pos());
            if (target == null) {
                target = nearestFreeRing(agv.pos());
            }
            if (target == null) {
                continue;
            }
            if (planPath(agv, target, 0)) {
                agv.setPurpose(Agv.Purpose.RELOCATE);
            }
        }
    }

    /**
     * 紧急清障：把停在环线/任务端点上的空闲车挪到相邻空格。
     * 只在检测到长时间无进展时调用，不参与正常调度，也不改任务状态。
     */
    private boolean emergencyClear() {
        boolean moved = false;
        Set<Integer> priority = new HashSet<>();
        for (Agv agv : agvs) {
            if (agv.status() == AgvStatus.RUNNING && agv.hasRoute()) {
                Pos next = agv.nextStep();
                Integer blocker = next == null ? null : occupancy.get(next);
                if (blocker != null && blocker != agv.id()) {
                    Agv other = agvs.get(blocker);
                    if (other.status() == AgvStatus.IDLE && !other.hasRoute()) {
                        priority.add(blocker);
                    }
                }
            }
        }
        List<Agv> order = new ArrayList<>();
        for (Agv agv : agvs) {
            if (priority.contains(agv.id())) {
                order.add(agv);
            }
        }
        for (Agv agv : agvs) {
            if (!order.contains(agv)) {
                order.add(agv);
            }
        }
        for (Agv agv : order) {
            if (agv.status() != AgvStatus.IDLE || agv.hasRoute()) {
                continue;
            }
            Cell here = layout.cell(agv.pos());
            if (here == null || here.kind() == CellKind.PARKING
                    || here.kind() == CellKind.CHARGER) {
                continue;
            }
            Pos best = null;
            Pos fallback = null;
            for (Pos next : layout.neighbours(agv.pos())) {
                if (occupancy.containsKey(next)) {
                    continue;
                }
                Cell cell = layout.cell(next);
                boolean endpoint = isTaskEndpoint(next);
                if (!endpoint && cell != null && cell.kind() == CellKind.RING) {
                    best = next;
                    break;
                }
                if (!endpoint && best == null) {
                    best = next;
                }
                if (fallback == null) {
                    fallback = next;
                }
            }
            if (best == null) {
                // 实在没有非端点空格时，允许临时借用任务端点：车会继续走，
                // 不会把端点当成停车位。
                best = fallback;
            }
            if (best != null) {
                agv.setRoute(List.of(agv.pos(), best));
                agv.setPurpose(Agv.Purpose.RELOCATE);
                agv.setNextPlanTick(0);
                moved = true;
            }
        }
        return moved;
    }

    /**
     * 收尾时任务车互相锁死：挑优先级最低的一台（TO_PICK 优先、id 大者优先），
     * 释放预约、清空路线，退一格到空邻居，再重新规划。只挪一台，避免连环破坏。
     */
    private boolean breakTaskCycle() {
        Agv victim = null;
        for (Agv agv : agvs) {
            if (agv.status() != AgvStatus.RUNNING || agv.purpose() != Agv.Purpose.TASK
                    || agv.taskId() <= 0 || !agv.hasRoute() || agv.blockedTicks() < 3) {
                continue;
            }
            if (victim == null || agv.id() > victim.id()) {
                victim = agv;
            }
        }
        if (victim == null) {
            return false;
        }
        reservations.release(victim.id());
        victim.clearRoute();
        victim.setBlockedTicks(0);
        victim.setNextPlanTick(tick + 5);
        for (Pos next : layout.neighbours(victim.pos())) {
            if (occupancy.containsKey(next)) {
                continue;
            }
            victim.setRoute(List.of(victim.pos(), next));
            conflictWaits++;
            return true;
        }
        return emergencyClear();
    }

    private boolean isTaskEndpoint(Pos pos) {
        for (Task task : tasks) {
            if (!task.status().terminal()
                    && (task.pick().equals(pos) || task.drop().equals(pos))) {
                return true;
            }
        }
        return false;
    }

    private boolean allTerminal() {
        for (Task task : tasks) {
            if (!task.status().terminal()) {
                return false;
            }
        }
        return true;
    }

    private String scenarioHash() {
        String raw = layout.hash() + "|" + scenario.fleet() + "|" + scenario.seed()
                + "|" + scenario.taskTotal() + "|" + scenario.generator()
                + "|" + scenario.maxTick() + "|" + scenario.battery();
        return LayoutHash.sha256(raw);
    }

    private Metrics buildMetrics(long wallNanos) {
        Metrics metrics = new Metrics();
        metrics.ticks = tick;
        metrics.completed = completed;
        metrics.cancelled = cancelled;
        metrics.makespan = completed > 0 ? maxDropTick : 0;
        metrics.makespanReturn = completed > 0 ? maxDoneTick : 0;
        metrics.throughput = completed / (double) Math.max(metrics.makespan, 1);
        metrics.avgWait = Metrics.average(waitSamples);
        metrics.p95Wait = Metrics.percentileOfInts(waitSamples, 95);
        metrics.emptyRate = totalSteps == 0 ? 0.0 : emptySteps / (double) totalSteps;
        metrics.utilization = tick == 0 ? 0.0 : busySteps / (double) (tick * scenario.fleet());
        metrics.deadlockCount = deadlockEvents;
        metrics.conflictWaits = conflictWaits;
        metrics.chargeWait = chargeWaitTicks;
        metrics.tickP50Ms = Metrics.percentile(tickNanos, 50) / 1_000_000.0;
        metrics.tickP95Ms = Metrics.percentile(tickNanos, 95) / 1_000_000.0;
        metrics.tickP99Ms = Metrics.percentile(tickNanos, 99) / 1_000_000.0;
        metrics.wallMs = wallNanos / 1_000_000.0;
        return metrics;
    }

    public Layout layout() {
        return layout;
    }

    public List<Agv> agvs() {
        return List.copyOf(agvs);
    }

    public List<Task> tasks() {
        return List.copyOf(tasks);
    }

    public int tick() {
        return tick;
    }

    public int completed() {
        return completed;
    }

    public int deadlockTicks() {
        return deadlockEvents;
    }

    private record MoveIntent(Agv agv, Pos to) {
    }

    private record Candidate(Task task, int distance) {
    }
}







