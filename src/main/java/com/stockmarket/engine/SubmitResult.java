package com.stockmarket.engine;

import com.stockmarket.model.Order;
import com.stockmarket.model.Trade;

import java.util.List;

/**
 * 撮合结果（SubmitResult）—— 一次「提交订单」的完整回执。
 *
 * <p>包含两部分信息：
 * <ul>
 *   <li>{@code order}：这张订单提交后的最终状态（全部成交 / 部分成交 / 挂单等待）；</li>
 *   <li>{@code trades}：本次提交「新产生」的成交记录列表（可能 0 笔，也可能多笔）。</li>
 * </ul>
 *
 * <p>为什么单独定义一个类，而不是直接返回 List&lt;Trade&gt;？
 * 因为调用方通常两样都想知道——既要拿成交记录写日志、算盈亏，
 * 也要知道这张订单最后到底成交了多少、是挂单了还是作废了。
 */
public class SubmitResult {

    private final Order order;
    private final List<Trade> trades;

    public SubmitResult(Order order, List<Trade> trades) {
        this.order = order;
        this.trades = List.copyOf(trades); // 不可变副本，防止外部修改内部状态
    }

    public Order getOrder() {
        return order;
    }

    public List<Trade> getTrades() {
        return trades;
    }

    public boolean hasTrades() {
        return !trades.isEmpty();
    }

    @Override
    public String toString() {
        return "提交订单 " + order + "，本次产生 " + trades.size() + " 笔成交";
    }
}
