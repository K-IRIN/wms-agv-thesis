package com.wmssim.kernel.model;

/**
 * 仿真时间单位：固定步长，从 0 开始，只增不减。
 *
 * <p>内核里所有"时间"都只能是 {@code Tick}，不许读墙钟（ADR-002）。
 */
public record Tick(long value) implements Comparable<Tick> {

    public Tick {
        if (value < 0) {
            throw new IllegalArgumentException("tick must be >= 0, got " + value);
        }
    }

    public static Tick zero() {
        return new Tick(0);
    }

    public Tick next() {
        return new Tick(value + 1);
    }

    @Override
    public int compareTo(Tick other) {
        return Long.compare(value, other.value);
    }
}
