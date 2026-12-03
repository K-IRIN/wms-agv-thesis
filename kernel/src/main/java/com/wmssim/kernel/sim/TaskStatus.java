package com.wmssim.kernel.sim;

/** 任务 8 态；数值写进 trace，顺序就是论文状态机的编号。 */
public enum TaskStatus {
    PENDING(0),
    TO_PICK(1),
    PICKING(2),
    TO_DROP(3),
    DROPPING(4),
    RETURNING(5),
    DONE(6),
    CANCELLED(7);

    private final int code;

    TaskStatus(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public boolean terminal() {
        return this == DONE || this == CANCELLED;
    }
}
