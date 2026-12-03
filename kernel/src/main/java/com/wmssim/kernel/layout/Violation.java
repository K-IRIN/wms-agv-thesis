package com.wmssim.kernel.layout;

/** 一条布局校验失败记录。rule 用 A1–A6 或 LAYOUT。 */
public record Violation(String rule, String message) {

    @Override
    public String toString() {
        return rule + ": " + message;
    }
}
