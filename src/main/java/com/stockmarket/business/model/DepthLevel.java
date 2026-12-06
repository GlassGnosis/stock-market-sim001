package com.stockmarket.business.model;

import java.math.BigDecimal;

/**
 * 盘口一档：某个价位上还挂着多少股、几张单。
 *
 * <p>界面画五档盘口需要的是「价格 + 数量」这样的结构化数据，
 * 而不是 {@code depthAsText()} 拼好的字符串——字符串只能给人看，
 * 表格控件没法拿它排序、着色、算总量。
 *
 * <p>用 {@code record} 是因为它天生不可变：这一档一旦取出来，
 * 就是那一刻的快照，之后订单簿怎么变都跟它无关。
 */
public record DepthLevel(BigDecimal price, int quantity, int orderCount) {
}
