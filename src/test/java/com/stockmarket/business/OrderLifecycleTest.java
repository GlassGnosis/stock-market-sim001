package com.stockmarket.business;

import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 订单生命周期测试：挂单冻结 → 成交扣减 → 撤单解冻（第 11 周）。
 *
 * <p>和 {@link MatchingEngineTest} 的分工：那边测「价格-时间优先」这些撮合规则，
 * 这边只测「钱和券在订单的一生里怎么流动」。
 */
class OrderLifecycleTest {

    private static final String SYMBOL = "AAPL";

    private MatchingEngine engine;
    private Account alice;
    private Account bob;

    @BeforeEach
    void setUp() {
        engine = new MatchingEngine(List.of(SYMBOL));

        alice = new Account("alice", new BigDecimal("100000.00"));
        bob = new Account("bob", new BigDecimal("100000.00"));
        alice.addPosition(SYMBOL, 1000);
        bob.addPosition(SYMBOL, 1000);

        engine.registerAccount(alice);
        engine.registerAccount(bob);
    }

    @Test
    @DisplayName("挂买单会把钱冻住，撤单后原样退回，订单簿也清空")
    void placingABidFreezesCashAndCancelReleasesIt() {
        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY,
                new BigDecimal("100.00"), 100);

        // 挂单后：可用少 10000，冻结多 10000
        assertMoney("90000.00", bob.getCash());
        assertMoney("10000.00", bob.getFrozenCash());
        assertEquals(100, engine.getBook(SYMBOL).totalQuantity(Side.BUY));

        Order cancelled = engine.cancelOrder(result.getOrder().getId());

        assertEquals("CANCELLED", cancelled.getStatus().name());
        assertMoney("100000.00", bob.getCash());
        assertMoney("0.00", bob.getFrozenCash());
        assertEquals(0, engine.getBook(SYMBOL).totalQuantity(Side.BUY));
    }

    @Test
    @DisplayName("成交后按成交价扣款：按限价多冻的差价必须退回可用")
    void extraReservedCashIsRefundedAfterTrade() {
        // alice 先挂卖，成为被动方；bob 后出更高的价，按 alice 的 175.50 成交
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("175.50"), 200);
        engine.submitOrder("bob", SYMBOL, Side.BUY, new BigDecimal("176.00"), 200);

        // bob 冻结过 176.00 x 200 = 35200，实际只花了 35100，多冻的 100 已经退回
        assertMoney("64900.00", bob.getCash());
        assertMoney("0.00", bob.getFrozenCash());
        assertEquals(1200, bob.getTotalPosition(SYMBOL));

        // alice 的股数从冻结里交割出去，钱进可用
        assertMoney("135100.00", alice.getCash());
        assertMoney("0.00", alice.getFrozenCash());
        assertEquals(800, alice.getTotalPosition(SYMBOL));
        assertEquals(0, alice.getFrozenPosition(SYMBOL));
    }

    @Test
    @DisplayName("挂卖单冻结持仓后，无法再用这部分股票下新卖单（防超卖）")
    void restingSellOrderPreventsOverSelling() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("180.00"), 300);

        assertEquals(700, alice.getPosition(SYMBOL));
        assertEquals(300, alice.getFrozenPosition(SYMBOL));

        // 只剩 700 股可用，却想卖 800 股
        assertThrows(IllegalStateException.class,
                () -> engine.submitOrder("alice", SYMBOL, Side.SELL,
                        new BigDecimal("180.00"), 800));
    }

    @Test
    @DisplayName("已全部成交的订单不能再撤，撤销不存在的订单也要报错")
    void cannotCancelFinishedOrUnknownOrder() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("150.00"), 100);
        SubmitResult bobBuy = engine.submitOrder("bob", SYMBOL, Side.BUY,
                new BigDecimal("150.00"), 100);

        // 这张买单已经全部成交，不在挂单表里了
        assertThrows(IllegalArgumentException.class,
                () -> engine.cancelOrder(bobBuy.getOrder().getId()));

        assertThrows(IllegalArgumentException.class, () -> engine.cancelOrder(9999L));
    }

    @Test
    @DisplayName("撤单只解冻剩余部分：部分成交的单撤掉后，已成交那部分的钱不再退回")
    void cancelOnlyReleasesTheRemainingPart() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);

        // bob 想买 300 股，只成交 100 股，剩 200 股挂在买盘
        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY,
                new BigDecimal("100.00"), 300);
        long orderId = result.getOrder().getId();

        // 冻结的是剩余 200 股：100.00 x 200 = 20000
        assertMoney("20000.00", bob.getFrozenCash());
        assertMoney("70000.00", bob.getCash());

        engine.cancelOrder(orderId);

        // 撤单只退回剩余部分，已成交的 10000 已经付给 alice
        assertMoney("0.00", bob.getFrozenCash());
        assertMoney("90000.00", bob.getCash());
        assertEquals(0, engine.getLiveOrders().size());
    }

    @Test
    @DisplayName("订单可以拼成一行完整的 CSV，字段数和表头一致")
    void orderCanBeExportedAsCsvRow() {
        SubmitResult result = engine.submitOrder("bob", SYMBOL, Side.BUY,
                new BigDecimal("123.45"), 200);

        String row = result.getOrder().toCsvRow();

        assertEquals(Order.csvHeader().split(",").length, row.split(",").length);
        assertTrue(row.contains("bob"));
        assertTrue(row.contains("123.45"));
        assertTrue(row.endsWith("NEW"));
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "金额应为 " + expected + "，实际为 " + actual.toPlainString());
    }
}
