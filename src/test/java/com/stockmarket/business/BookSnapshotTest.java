package com.stockmarket.business;

import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.DepthLevel;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.Trade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 图形界面要用的那几个只读接口：盘口快照、成交快照、自成交防范。
 *
 * <p>这几个方法是给界面准备的，但正确性由业务层保证——
 * 界面拿到的东西不对，用户看到的数字就是错的。
 */
class BookSnapshotTest {

    private static final String SYMBOL = "AAPL";

    private MatchingEngine engine;
    private Account alice;
    private Account bob;

    @BeforeEach
    void setUp() {
        engine = new MatchingEngine(List.of(SYMBOL));
        alice = new Account("alice", new BigDecimal("100000.00"));
        bob = new Account("bob", new BigDecimal("100000.00"));
        engine.registerAccount(alice);
        engine.registerAccount(bob);
        alice.addPosition(SYMBOL, 1000);
        bob.addPosition(SYMBOL, 1000);
    }

    @Test
    @DisplayName("盘口快照按「卖盘价低在前、买盘价高在前」返回，并带上每档总量")
    void snapshotReturnsDepthInPriorityOrder() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("101.00"), 100);
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 200);
        engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("98.00"), 150);
        engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("99.00"), 250);

        BookSnapshot snapshot = engine.snapshot(SYMBOL, 5);

        assertEquals(2, snapshot.asks().size());
        assertEquals(0, new BigDecimal("100.00").compareTo(snapshot.asks().get(0).price()));
        assertEquals(0, new BigDecimal("101.00").compareTo(snapshot.asks().get(1).price()));

        assertEquals(2, snapshot.bids().size());
        assertEquals(0, new BigDecimal("99.00").compareTo(snapshot.bids().get(0).price()));
        assertEquals(250, snapshot.bids().get(0).quantity());

        assertEquals(0, new BigDecimal("100.00").compareTo(snapshot.bestAsk()));
        assertEquals(0, new BigDecimal("99.00").compareTo(snapshot.bestBid()));
        assertEquals(0, new BigDecimal("1.00").compareTo(snapshot.spread()));
    }

    @Test
    @DisplayName("同一价位挂多张单时，快照里合并成一个档位并累加数量")
    void snapshotMergesSamePriceLevel() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        engine.submitOrder("bob", SYMBOL, Side.SELL, new BigDecimal("100.00"), 60);

        BookSnapshot snapshot = engine.snapshot(SYMBOL, 5);
        assertEquals(1, snapshot.asks().size());

        DepthLevel level = snapshot.asks().get(0);
        assertEquals(160, level.quantity());
        assertEquals(2, level.orderCount());
    }

    @Test
    @DisplayName("只取前 N 档，多出来的不返回")
    void snapshotLimitsLevels() {
        for (int i = 0; i < 8; i++) {
            engine.submitOrder("alice", SYMBOL, Side.SELL,
                    new BigDecimal("100.00").add(BigDecimal.valueOf(i)), 10);
        }
        assertEquals(3, engine.snapshot(SYMBOL, 3).asks().size());
    }

    @Test
    @DisplayName("空盘口：最优价为 null，价差为 null，不会抛异常")
    void emptyBookIsSafe() {
        BookSnapshot snapshot = engine.snapshot(SYMBOL, 5);
        assertTrue(snapshot.asks().isEmpty());
        assertTrue(snapshot.bids().isEmpty());
        assertNull(snapshot.bestAsk());
        assertNull(snapshot.bestBid());
        assertNull(snapshot.spread());
        assertNull(snapshot.lastPrice());
    }

    @Test
    @DisplayName("成交快照按发生顺序返回最后 N 笔")
    void recentTradesReturnsTail() {
        for (int i = 0; i < 5; i++) {
            BigDecimal price = new BigDecimal("100.00").add(BigDecimal.valueOf(i));
            engine.submitOrder("alice", SYMBOL, Side.SELL, price, 10);
            engine.submitOrder("bob", SYMBOL, Side.BUY, price, 10);
        }
        List<Trade> tail = engine.recentTrades(3);
        assertEquals(3, tail.size());
        // 最新的那笔在最后
        assertEquals(0, new BigDecimal("104.00").compareTo(tail.get(2).getPrice()));
    }

    @Test
    @DisplayName("同一个账户的买卖单不会互相成交（自成交防范）")
    void sameAccountDoesNotTradeWithItself() {
        // alice 先挂卖单，再用同一个账户下买单
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        int before = engine.getTradeCount();

        var result = engine.submitOrder("alice", SYMBOL, Side.BUY,
                new BigDecimal("100.00"), 100);

        assertEquals(before, engine.getTradeCount(), "不应该产生成交");
        assertTrue(result.getTrades().isEmpty());
        // 卖单还在，买单挂到了买盘
        assertEquals(100, engine.snapshot(SYMBOL, 5).asks().get(0).quantity());
        assertEquals(100, engine.snapshot(SYMBOL, 5).bids().get(0).quantity());
    }

    @Test
    @DisplayName("跳过自己的单之后，还能和其他人正常成交")
    void stillMatchesOtherAccounts() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        engine.submitOrder("bob", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);

        // alice 的卖单被跳过，应该吃到 bob 那张
        var result = engine.submitOrder("alice", SYMBOL, Side.BUY, new BigDecimal("100.00"), 100);

        assertEquals(1, result.getTrades().size());
        assertEquals("bob", result.getTrades().get(0).getSellerId());
    }
}
