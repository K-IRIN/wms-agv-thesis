package com.wmssim.kernel.model;

/** 布局格子类型。RACK 不可行驶，其余类型都是可行驶格。 */
public enum CellKind {
    FLOOR,
    RING,
    RACK,
    DOCK,
    PARKING,
    CHARGER;

    public boolean drivable() {
        return this != RACK;
    }
}
