package com.wmssim.kernel.model;

/** 显式有向边：唯一真相，规划器与执行器都只能沿它走。 */
public record Edge(Pos from, Pos to) {
}
