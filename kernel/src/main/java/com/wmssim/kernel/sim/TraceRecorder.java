package com.wmssim.kernel.sim;

import com.wmssim.kernel.model.Pos;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * JSONL 轨迹写入器 + 哈希。
 *
 * <p>trace 里只有逻辑 tick，没有任何墙钟字段；哈希覆盖 RUN_START 到 RUN_END 的每一行。
 * 这样"同 scenario + 同 seed → 同哈希"才是可验证的。</p>
 */
public final class TraceRecorder {

    private final StringBuilder lines = new StringBuilder();
    private final MessageDigest digest;
    private int seq;
    private String hash;

    public TraceRecorder() {
        try {
            this.digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }

    private void line(int tick, String type, String fields) {
        seq++;
        String json = "{\"seq\":" + seq
                + ",\"tick\":" + tick
                + ",\"type\":\"" + type + "\""
                + (fields.isEmpty() ? "" : "," + fields)
                + "}";
        lines.append(json).append('\n');
        digest.update(json.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    private static String pos(Pos p) {
        return "[" + p.x() + "," + p.y() + "]";
    }

    public void runStart(int tick, String scenarioHash, String layoutHash,
                         int seed, int maxTick, int fleet, int tasks) {
        line(tick, "RUN_START",
                "\"scenario_hash\":\"" + scenarioHash + "\""
                        + ",\"layout_hash\":\"" + layoutHash + "\""
                        + ",\"seed\":" + seed
                        + ",\"max_tick\":" + maxTick
                        + ",\"fleet\":" + fleet
                        + ",\"tasks\":" + tasks);
    }

    public void taskCreated(int tick, int task, Pos pick, Pos drop) {
        line(tick, "TASK_CREATED", "\"task\":" + task
                + ",\"pick\":" + pos(pick)
                + ",\"drop\":" + pos(drop));
    }

    public void taskStatus(int tick, int task, TaskStatus from, TaskStatus to, int agv) {
        line(tick, "TASK_STATUS", "\"task\":" + task
                + ",\"from\":" + from.code()
                + ",\"to\":" + to.code()
                + ",\"agv\":" + agv);
    }

    public void moved(int tick, int agv, Pos from, Pos to) {
        line(tick, "AGV_MOVED", "\"agv\":" + agv
                + ",\"from\":" + pos(from)
                + ",\"to\":" + pos(to));
    }

    public void wait(int tick, int agv, String reason, Pos cell) {
        line(tick, "WAIT", "\"agv\":" + agv
                + ",\"reason\":\"" + reason + "\""
                + ",\"cell\":" + pos(cell));
    }

    public void charge(int tick, int agv, int battery) {
        line(tick, "CHARGE", "\"agv\":" + agv + ",\"battery\":" + battery);
    }

    public void chargeDone(int tick, int agv, int battery) {
        line(tick, "CHARGE_DONE", "\"agv\":" + agv + ",\"battery\":" + battery);
    }

    public void runEnd(int tick, int done, int cancelled, boolean completed) {
        line(tick, "RUN_END", "\"done\":" + done
                + ",\"cancelled\":" + cancelled
                + ",\"completed\":" + completed);
    }

    /** 必须在 runEnd 之后调用。 */
    public String hash() {
        if (hash == null) {
            byte[] bytes = digest.digest();
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            hash = hex.toString();
        }
        return hash;
    }

    public String text() {
        return lines.toString();
    }

    public int lineCount() {
        return seq;
    }
}
