package com.wmssim.kernel.sim;

/** AGV 的四个对外状态。P1 只用 IDLE / RUNNING / CHARGING，FAULT 留给 P3。 */
public enum AgvStatus {
    IDLE,
    RUNNING,
    CHARGING,
    FAULT
}
