package com.stockmarket.business.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * 一只股票在某一刻的盘口快照。
 *
 * <p>界面每次刷新拿一份快照去画，画的过程中订单簿被别的线程改了也不影响——
 * 快照里的列表是复制出来的，不是订单簿内部结构的视图。
 *
 * @param symbol    股票代码
 * @param asks      卖盘前 N 档，价低在前
 * @param bids      买盘前 N 档，价高在前
 * @param lastPrice 最新成交价；从未成交过为 null
 * @param spread    买卖价差；任一侧为空为 null
 */
public record BookSnapshot(String symbol,
                           List<DepthLevel> asks,
                           List<DepthLevel> bids,
                           BigDecimal lastPrice,
                           BigDecimal spread) {

    /** 最优卖价（卖一）；没有卖单返回 null */
    public BigDecimal bestAsk() {
        return asks.isEmpty() ? null : asks.get(0).price();
    }

    /** 最优买价（买一）；没有买单返回 null */
    public BigDecimal bestBid() {
        return bids.isEmpty() ? null : bids.get(0).price();
    }
}
