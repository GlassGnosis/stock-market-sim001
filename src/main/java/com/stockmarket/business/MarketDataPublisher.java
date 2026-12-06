package com.stockmarket.business;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 行情发布器（MarketDataPublisher）—— 业务层组件之一。
 *
 * <p><b>职责：把“刚刚成交了”这件事广播给所有关心的人。</b>
 * 作业 4.2 的第 5 步就是“向所有智能体广播市场更新”，
 * 之前的版本这里是个空的占位注释，现在补上了实现。
 *
 * <p>用的是<b>观察者模式（Observer）</b>：
 * <ul>
 *   <li>发布器只负责保存最新价、通知订阅者；</li>
 *   <li>订阅者是谁它不知道，也不需要知道——命令行界面、GUI、AI 智能体
 *       都可以订阅，引擎一行代码都不用改；</li>
 *   <li>这就是“变化点隔离”：界面形态是会变的，撮合规则不该跟着变。</li>
 * </ul>
 *
 * <p><b>线程安全</b>：{@code publish} 由撮合引擎在持锁状态下调用，
 * 监听器列表用 {@link java.util.concurrent.CopyOnWriteArrayList}，
 * 避免订阅时和广播时互相干扰。
 */
public class MarketDataPublisher {

    /**
     * 一条行情事件：某只股票刚刚以某个价格成交了多少股。
     *
     * <p>用 {@code record} 是 Java 16 之后的写法，等价于一个只有 getter
     * 的不可变类——行情事件一旦发出就不该被修改。
     */
    public record MarketDataEvent(String symbol, BigDecimal lastPrice,
                                  long tradeSequence, int quantity) {
    }

    /** 订阅者要实现的接口 */
    public interface Listener {
        void onMarketData(MarketDataEvent event);
    }

    /** 各股票的最新成交价 */
    private final Map<String, BigDecimal> lastPrices = new LinkedHashMap<>();

    /** 订阅者列表 */
    private final List<Listener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** 累计广播次数，便于自检 */
    private long publishCount;

    /** 订阅行情更新 */
    public void subscribe(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    /**
     * 广播一条成交行情，并更新最新价。
     *
     * <p>更新最新价放在锁里，回调订阅者放在锁外——订阅者可能是智能体线程，
     * 它在回调里下单会再去拿撮合引擎的锁；如果这里也持着锁回调，
     * 两把锁交叉就埋下死锁的可能。
     *
     * @param event 行情事件
     */
    public void publish(MarketDataEvent event) {
        synchronized (this) {
            lastPrices.put(event.symbol(), event.lastPrice());
            publishCount++;
        }
        for (Listener listener : listeners) {
            listener.onMarketData(event);
        }
    }

    /** 某只股票的最新成交价；从未成交过返回 null */
    public synchronized BigDecimal lastPrice(String symbol) {
        return lastPrices.get(symbol);
    }

    /** 全部最新价（只读副本） */
    public synchronized Map<String, BigDecimal> lastPrices() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(lastPrices));
    }

    /** 已广播的事件数 */
    public synchronized long publishCount() {
        return publishCount;
    }

    /** 所有已记录行情的股票代码 */
    public synchronized List<String> coveredSymbols() {
        return new ArrayList<>(lastPrices.keySet());
    }
}
