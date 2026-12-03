package com.wmssim.kernel.sim;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutHash;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Pos;
import com.wmssim.kernel.plan.BfsPathfinder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * P1 仿真引擎：贪心分配 + BFS + 单格互斥 + 低电充电 + trace。
 *
 * <p>关键约束：</p>
 * <ul>
 *   <li>每个 tick 每台车最多移动一格（I1）；</li>
 *   <li>同一格最多一台车（I2）；不允许对穿（I3）；</li>
 *   <li>所有集合遍历都按 id / 坐标排序，保证同 seed 同哈希（I9）；</li>
 *   <li>不读墙钟；耗时由构造时注入的 {@link LongSupplier} 提供，只进 metrics。</li>
 * </ul>
 *
 * <p>P1 故意不做预约表与死锁恢复：先让单格互斥 + 单向环 + 等待位跑通，
 * 死锁检测只计数，为 P2 的准入策略留对照。</p>
 */
public final class Simulator {

    public static final int LOW_BATTERY = 20;
    public static final int CHARGE_TO = 80;
    public static final int CHARGE_PER_TICK = 5;
    public static final int PICK_TICKS = 2;
    public static final int DROP_TICKS = 2;
    public static final int STALL_LIMIT = 600;
    /**
     * P1 只验证布局/移动/trace，电量消耗暂设为 0；M3 接入充电后改为 1。
     * 这样 P1 场景不会被“充电桩排队”干扰，充电逻辑本身已在代码里。
     */
    public static final int BATTERY_DRAIN_PER_MOVE = 0;

    private final Layout layout;
    private final Scenario scenario;
    private final BfsPathfinder pathfinder;
    private final LongSupplier nanoClock;
    private final TraceRecorder trace = new TraceRecorder();

    private final List<Agv> agvs = new ArrayList<>();
    private final List<Task> tasks;
    private final Map<Integer, Task> taskById = new HashMap<>();
    private final Map<Pos, Integer> occupancy = new HashMap<>();
    private final Set<Pos> reservedChargers = new HashSet<>();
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
    private int deadlockTicks;
    private int maxDropTick;
    private int maxDoneTick;

    public Simulator(Layout layout, Scenario scenario, LongSupplier nanoClock) {
        this.layout = layout;
        this.scenario = scenario;
        this.nanoClock = nanoClock;
        this.pathfinder = new BfsPathfinder(layout);
        this.tasks = TaskFactory.create(layout, scenario.taskTotal(), scenario.seed());
        for (Task task : tasks) {
            taskById.put(task.id(), task);
        }
        spawnFleet();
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
                // 不是 wait-for 环，而是“谁都不动”的活锁；P1 先计数并停跑，
                // 不让一个坏场景空转 30000 tick。
                deadlockTicks++;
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
        if (hasWaitCycle()) {
            deadlockTicks++;
        }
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
            if (agv.battery() <= LOW_BATTERY) {
                assignCharge(agv);
                continue;
            }

            Task best = null;
            List<Pos> bestPath = null;
            int bestDistance = Integer.MAX_VALUE;
            for (Task candidate : pending) {
                if (candidate.status() != TaskStatus.PENDING) {
                    continue;
                }
                List<Pos> path = pathfinder.path(agv.pos(), candidate.pick());
                if (path == null) {
                    continue;
                }
                int distance = path.size() - 1;
                if (distance < bestDistance
                        || (distance == bestDistance && (best == null || candidate.id() < best.id()))) {
                    best = candidate;
                    bestPath = path;
                    bestDistance = distance;
                }
            }
            if (best != null) {
                assignTask(agv, best, bestPath);
            }
        }
    }

    private void assignTask(Agv agv, Task task, List<Pos> path) {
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
        } else {
            agv.setRoute(path);
        }
    }

    private void assignCharge(Agv agv) {
        Pos best = null;
        List<Pos> bestPath = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Pos charger : layout.chargerCells()) {
            if (reservedChargers.contains(charger) || occupancy.containsKey(charger)) {
                continue;
            }
            List<Pos> path = pathfinder.path(agv.pos(), charger);
            if (path == null) {
                continue;
            }
            int distance = path.size() - 1;
            if (distance < bestDistance) {
                best = charger;
                bestPath = path;
                bestDistance = distance;
            }
        }
        if (best == null) {
            chargeWaitTicks++;
            trace.wait(tick, agv.id(), "charger_busy", agv.pos());
            return;
        }
        reservedChargers.add(best);
        agv.setChargeTarget(best);
        agv.setPurpose(Agv.Purpose.CHARGE);
        agv.setStatus(AgvStatus.RUNNING);
        if (agv.pos().equals(best)) {
            agv.clearRoute();
            agv.setStatus(AgvStatus.CHARGING);
            trace.charge(tick, agv.id(), agv.battery());
        } else {
            agv.setRoute(bestPath);
        }
    }

    private void moveAll() {
        List<MoveIntent> intents = new ArrayList<>();
        for (Agv agv : agvs) {
            if (!agv.hasRoute()) {
                continue;
            }
            Pos next = agv.nextStep();
            if (next != null) {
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
            agv.drain(BATTERY_DRAIN_PER_MOVE);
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
                trace.wait(tick, intent.agv().id(), "cell_occupied", intent.agv().pos());
            }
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

        if (task.status() == TaskStatus.PICKING) {
            agv.tickWork();
            if (agv.workTicks() == 0) {
                task.transitionTo(TaskStatus.TO_DROP, tick);
                agv.setLoaded(true);
                List<Pos> path = pathfinder.path(agv.pos(), task.drop());
                if (path == null) {
                    cancelTask(task, agv, TaskStatus.PICKING);
                    return;
                }
                agv.setRoute(path);
                trace.taskStatus(tick, task.id(), TaskStatus.PICKING, TaskStatus.TO_DROP, agv.id());
            }
            return;
        }

        if (task.status() == TaskStatus.TO_DROP && agv.pos().equals(task.drop())) {
            task.transitionTo(TaskStatus.DROPPING, tick);
            agv.clearRoute();
            agv.setWorkTicks(DROP_TICKS);
            trace.taskStatus(tick, task.id(), TaskStatus.TO_DROP, TaskStatus.DROPPING, agv.id());
            return;
        }

        if (task.status() == TaskStatus.DROPPING) {
            agv.tickWork();
            if (agv.workTicks() == 0) {
                task.transitionTo(TaskStatus.RETURNING, tick);
                trace.taskStatus(tick, task.id(), TaskStatus.DROPPING, TaskStatus.RETURNING, agv.id());
                task.transitionTo(TaskStatus.DONE, tick);
                trace.taskStatus(tick, task.id(), TaskStatus.RETURNING, TaskStatus.DONE, agv.id());
                completed++;
                maxDropTick = Math.max(maxDropTick, task.dropTick());
                maxDoneTick = Math.max(maxDoneTick, task.doneTick());
                waitSamples.add(task.waitTicks());
                agv.resetTask();
                agv.setStatus(AgvStatus.IDLE);
            }
        }
    }

    private void cancelTask(Task task, Agv agv, TaskStatus from) {
        task.transitionTo(TaskStatus.CANCELLED, tick);
        cancelled++;
        trace.taskStatus(tick, task.id(), from, TaskStatus.CANCELLED, agv.id());
        agv.resetTask();
        agv.setStatus(AgvStatus.IDLE);
    }

    private void handleChargeWork(Agv agv) {
        if (agv.status() == AgvStatus.RUNNING && agv.pos().equals(agv.chargeTarget())) {
            agv.setStatus(AgvStatus.CHARGING);
            trace.charge(tick, agv.id(), agv.battery());
            return;
        }
        if (agv.status() != AgvStatus.CHARGING) {
            return;
        }
        agv.setBattery(agv.battery() + CHARGE_PER_TICK);
        chargeWaitTicks++;
        if (agv.battery() >= CHARGE_TO) {
            reservedChargers.remove(agv.pos());
            agv.resetTask();
            agv.setStatus(AgvStatus.IDLE);
            trace.chargeDone(tick, agv.id(), agv.battery());
        }
    }

    private void relocateIdle() {
        for (Agv agv : agvs) {
            if (agv.status() != AgvStatus.IDLE) {
                continue;
            }
            if (agv.hasRoute()) {
                continue;
            }
            if (agv.purpose() == Agv.Purpose.RELOCATE) {
                agv.setPurpose(Agv.Purpose.NONE);
            }
            var cell = layout.cell(agv.pos());
            if (cell == null
                    || cell.kind() == CellKind.PARKING
                    || cell.kind() == CellKind.CHARGER) {
                continue;
            }

            // 收工车一律回停车位。环格是单行道，停在上面会把后面整队堵死。
            Pos target = nearestFreeParking(agv.pos());
            if (target == null) {
                target = nearestFreeRing(agv.pos());
            }
            if (target == null) {
                continue;
            }
            List<Pos> path = pathfinder.path(agv.pos(), target);
            if (path != null && path.size() > 1) {
                agv.setRoute(path);
                agv.setPurpose(Agv.Purpose.RELOCATE);
            }
        }
    }

    /** 优先把空闲车塞进停车位，让出环线、月台和充电位。 */
    private Pos nearestFreeParking(Pos from) {
        Pos best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Pos parking : layout.parkingCells()) {
            if (occupancy.containsKey(parking)) {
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
            if (occupancy.containsKey(ring)) {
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
                Integer occupant = occupancy.get(agv.nextStep());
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
        metrics.deadlockCount = deadlockTicks;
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
        return deadlockTicks;
    }

    private record MoveIntent(Agv agv, Pos to) {
    }
}
