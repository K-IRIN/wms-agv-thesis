package com.wmssim.kernel.sim;

/**
 * 可复现随机数：SplitMix64。
 *
 * <p>不使用 {@code java.util.Random}，避免不同 JDK 实现带来的序列差异；状态就是 seed。</p>
 */
public final class Rng {

    private long state;

    public Rng(long seed) {
        this.state = seed;
    }

    public long nextLong() {
        state += 0x9E3779B97F4A7C15L;
        long z = state;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound 必须为正: " + bound);
        }
        return (int) ((nextLong() >>> 1) % bound);
    }
}
