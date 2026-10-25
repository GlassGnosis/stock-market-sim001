package com.stockmarket.business;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 订单路由器（OrderRouter）—— 业务层组件之一。
 *
 * <p><b>它的职责只有一个：按股票代码把订单送到对应的订单簿。</b>
 * 作业文档把它列为业务层的第一个组件，因为撮合引擎不应该关心
 * “我有几本订单簿、它们放在哪个 Map 里”，那是路由的活。
 *
 * <p>拆出来以后有两个好处：
 * <ul>
 *   <li>撮合引擎里不再出现 {@code Map<String, OrderBook>} 这种容器细节；</li>
 *   <li>以后要加新股票、或者按板块分片，只改这里，引擎不动。</li>
 * </ul>
 *
 * <p><b>为什么每只股票必须是一本独立的订单簿？</b>
 * 不同股票的订单绝不能互相撮合。路由本身就是在物理上保证这件事——
 * 同一只股票的单进同一个 OrderBook，不同股票永远碰不到一起。
 */
public class OrderRouter {

    /** 股票代码 -> 订单簿。用 LinkedHashMap 让遍历顺序和配置里的顺序一致 */
    private final Map<String, OrderBook> books = new LinkedHashMap<>();

    /**
     * @param symbols 股票代码集合，每只股票初始化一本空订单簿
     * @throws IllegalArgumentException 集合为空
     */
    public OrderRouter(Collection<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            throw new IllegalArgumentException("至少需要一只股票");
        }
        for (String symbol : symbols) {
            books.put(symbol, new OrderBook(symbol));
        }
    }

    /**
     * 按代码取订单簿，取不到返回 null。
     * 用于“查询”语义，比如界面刷新时读盘口。
     */
    public OrderBook book(String symbol) {
        return books.get(symbol);
    }

    /**
     * 按代码取订单簿，取不到直接抛异常。
     * 用于“下单”语义：股票代码写错属于调用方的错误，必须当场暴露。
     *
     * @throws IllegalArgumentException 股票代码不存在
     */
    public OrderBook require(String symbol) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            throw new IllegalArgumentException("股票代码不存在：" + symbol);
        }
        return book;
    }

    /** 系统里一共有哪些股票（只读） */
    public Set<String> symbols() {
        return Collections.unmodifiableSet(books.keySet());
    }

    /** 订单簿数量 */
    public int size() {
        return books.size();
    }
}
