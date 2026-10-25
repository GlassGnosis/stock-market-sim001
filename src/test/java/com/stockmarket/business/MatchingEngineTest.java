package com.stockmarket.business;

import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.business.model.Trade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 撮合引擎单元测试（JUnit 5）。
 *
 * <p>这些测试用例把「撮合规则」用代码固化下来：只要规则被改坏，
 * 测试就会红。这也是作业里「核心引擎阶段」要求的交付物之一
 * （MatchingEngine + 单元测试）。
 *
 * <p>测试方法名用英文（Java 标识符惯例），中文说明放在
 * {@code @DisplayName} 里，运行报告读起来一目了然。
 */
class MatchingEngineTest {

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

        // 给两个账户预置底仓，方便测试卖出
        alice.addPosition(SYMBOL, 1000);
        bob.addPosition(SYMBOL, 1000);
    }

    // ------------------------------------------------------------------
    // 1. 核心规则：成交价取被动方报价
    // ------------------------------------------------------------------

    @Test
    @DisplayName("成交价必须取被动方（先挂单方）的报价，而不是新订单的报价")
    void dealPriceComesFromRestingOrder() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("105.00"), 100);

        assertEquals(1, result.getTrades().size());
        Trade trade = result.getTrades().get(0);
        assertMoney("100.00", trade.getPrice()); // 不是 105.00
        assertEquals(100, trade.getQuantity());
        assertEquals("alice", trade.getSellerId());
        assertEquals("bob", trade.getBuyerId());
        assertTrue(result.getOrder().isFilled());
    }

    // ------------------------------------------------------------------
    // 2. 价格不满足时不成交，订单挂入订单簿
    // ------------------------------------------------------------------

    @Test
    @DisplayName("买价低于卖价时不成交，订单挂入订单簿等待")
    void noMatchWhenPriceNotSatisfied() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("99.00"), 100);

        assertFalse(result.hasTrades(), "不应产生任何成交");
        assertEquals(100, result.getOrder().getRemaining(), "剩余数量应全部挂单");
        assertMoney("99.00", engine.getBook(SYMBOL).bestPrice(Side.BUY));
        assertMoney("100.00", engine.getBook(SYMBOL).bestPrice(Side.SELL));
        assertMoney("1.00", engine.getBook(SYMBOL).spread());
    }

    // ------------------------------------------------------------------
    // 3. 同价位的时间优先
    // ------------------------------------------------------------------

    @Test
    @DisplayName("同价位时遵循「时间优先」：先挂的卖单先被成交")
    void timePriorityOnSamePrice() {
        Order firstAsk = engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100).getOrder();
        Order secondAsk = engine.submitOrder("bob", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100).getOrder();

        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("100.00"), 100);

        assertEquals(1, result.getTrades().size());
        assertEquals(firstAsk.getId(), result.getTrades().get(0).getSellOrderId(),
                "应先成交先挂的那张卖单 #" + firstAsk.getId());
        assertTrue(secondAsk.getId() != firstAsk.getId());
    }

    // ------------------------------------------------------------------
    // 4. 大单连续吃多档（while 循环，不是只吃一档）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("大单可以连续吃掉多个价位档，而不是只成交一档")
    void sweepMultiplePriceLevels() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("101.00"), 100);

        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("101.00"), 150);

        assertEquals(2, result.getTrades().size(), "应产生 2 笔成交");
        assertMoney("100.00", result.getTrades().get(0).getPrice());
        assertEquals(100, result.getTrades().get(0).getQuantity());
        assertMoney("101.00", result.getTrades().get(1).getPrice());
        assertEquals(50, result.getTrades().get(1).getQuantity());
        assertTrue(result.getOrder().isFilled());
        assertEquals(50, engine.getBook(SYMBOL).totalQuantity(Side.SELL), "101.00 档应还剩 50 股");
    }

    // ------------------------------------------------------------------
    // 5. 部分成交：剩余部分挂单
    // ------------------------------------------------------------------

    @Test
    @DisplayName("部分成交后，剩余数量应继续挂在订单簿里等待")
    void partiallyFilledOrderRestsInBook() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);

        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("100.00"), 250);

        assertEquals(1, result.getTrades().size());
        assertEquals(100, result.getOrder().getFilledQuantity());
        assertEquals(150, result.getOrder().getRemaining());
        assertTrue(result.getOrder().getStatus().name().startsWith("PARTIALLY"));
        assertMoney("100.00", engine.getBook(SYMBOL).bestPrice(Side.BUY));
    }

    // ------------------------------------------------------------------
    // 6. 资金与持仓的划转
    // ------------------------------------------------------------------

    @Test
    @DisplayName("成交后买方付钱拿股票、卖方给股票收钱，金额正确")
    void settleTransfersCashAndShares() {
        BigDecimal aliceCashBefore = alice.getCash();
        BigDecimal bobCashBefore = bob.getCash();
        int aliceHoldingBefore = alice.getPosition(SYMBOL);
        int bobHoldingBefore = bob.getPosition(SYMBOL);

        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);
        engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("100.00"), 100);

        assertMoney(aliceCashBefore.add(new BigDecimal("10000.00")).toPlainString(), alice.getCash());
        assertMoney(bobCashBefore.subtract(new BigDecimal("10000.00")).toPlainString(), bob.getCash());
        assertEquals(aliceHoldingBefore - 100, alice.getPosition(SYMBOL));
        assertEquals(bobHoldingBefore + 100, bob.getPosition(SYMBOL));
    }

    // ------------------------------------------------------------------
    // 7. 异常校验
    // ------------------------------------------------------------------

    @Test
    @DisplayName("现金不足时提交买单应抛出 IllegalStateException，且订单不进入订单簿")
    void rejectWhenInsufficientCash() {
        Account poor = new Account("poor", new BigDecimal("100.00"));
        engine.registerAccount(poor);

        assertThrows(IllegalStateException.class,
                () -> engine.submitOrder("poor", SYMBOL, Side.BUY, new BigDecimal("100.00"), 100));
        assertNull(engine.getBook(SYMBOL).bestPrice(Side.BUY), "被拒绝的订单不应进入订单簿");
    }

    @Test
    @DisplayName("持仓不足时提交卖单应抛出 IllegalStateException")
    void rejectWhenInsufficientPosition() {
        assertThrows(IllegalStateException.class,
                () -> engine.submitOrder("bob", SYMBOL, Side.SELL, new BigDecimal("100.00"), 5000));
    }

    @Test
    @DisplayName("账户不存在或股票代码不存在时应抛出 IllegalArgumentException")
    void rejectUnknownAccountOrSymbol() {
        assertThrows(IllegalArgumentException.class,
                () -> engine.submitOrder("nobody", SYMBOL, Side.BUY, new BigDecimal("100.00"), 10));
        assertThrows(IllegalArgumentException.class,
                () -> engine.submitOrder("alice", "XXXX", Side.BUY, new BigDecimal("100.00"), 10));
    }

    @Test
    @DisplayName("委托数量非法（0 或负数）时应抛出 IllegalArgumentException")
    void rejectInvalidQuantity() {
        assertThrows(IllegalArgumentException.class,
                () -> engine.submitOrder("alice", SYMBOL, Side.BUY, new BigDecimal("100.00"), 0));
        assertThrows(IllegalArgumentException.class,
                () -> engine.submitOrder("alice", SYMBOL, Side.BUY, new BigDecimal("100.00"), -5));
    }

    // ------------------------------------------------------------------
    // 工具方法
    // ------------------------------------------------------------------

    /**
     * 比较金额。注意不要用 assertEquals(expected, actual) 直接比 BigDecimal，
     * 因为 BigDecimal 的 equals 连「小数位数」都要一样（100.0 不等于 100.00），
     * 正确做法是用 compareTo 只比数值大小。
     */
    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "金额应为 " + expected + "，实际为 " + actual);
    }
}
