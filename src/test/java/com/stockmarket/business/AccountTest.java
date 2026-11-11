package com.stockmarket.business;

import com.stockmarket.business.model.Account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 账户「可用 / 冻结」双账本的单元测试（第 11 周：余额管理）。
 *
 * <p>这一组测试不经过撮合引擎，直接针对 {@link Account}，
 * 因为冻结规则本身和撮合规则是两件事，分开测出问题才知道是谁错了。
 */
class AccountTest {

    private static final String SYMBOL = "AAPL";

    private Account account;

    @BeforeEach
    void setUp() {
        account = new Account("tester", new BigDecimal("100000.00"));
    }

    @Test
    @DisplayName("挂买单冻结后：可用减少、冻结增加，但总额不变")
    void reserveCashMovesMoneyBetweenPockets() {
        account.reserveCash(new BigDecimal("10000.00"));

        assertMoney("90000.00", account.getCash());
        assertMoney("10000.00", account.getFrozenCash());
        assertMoney("100000.00", account.getTotalCash());
    }

    @Test
    @DisplayName("可用余额不足时不允许冻结，账户状态保持不变")
    void reserveCashRejectsWhenNotEnough() {
        assertThrows(IllegalStateException.class,
                () -> account.reserveCash(new BigDecimal("100001.00")));

        assertMoney("100000.00", account.getCash());
        assertMoney("0.00", account.getFrozenCash());
    }

    @Test
    @DisplayName("撤单解冻后，可用现金恢复原样")
    void releaseCashRestoresAvailable() {
        account.reserveCash(new BigDecimal("10000.00"));
        account.releaseCash(new BigDecimal("10000.00"));

        assertMoney("100000.00", account.getCash());
        assertMoney("0.00", account.getFrozenCash());
    }

    @Test
    @DisplayName("成交付款：按限价冻结、按成交价扣款，多冻的差价退回可用")
    void payFromFrozenRefundsTheDifference() {
        // 下买单时按限价 176.00 x 200 冻结 35200.00
        BigDecimal reserved = new BigDecimal("35200.00");
        account.reserveCash(reserved);

        // 实际以 175.50 x 200 = 35100.00 成交
        account.payFromFrozen(reserved, new BigDecimal("35100.00"));

        // 冻结清零；可用 = 100000 - 35100，那 100 块差价已经退回来了
        assertMoney("0.00", account.getFrozenCash());
        assertMoney("64900.00", account.getCash());
    }

    @Test
    @DisplayName("挂卖单冻结持仓：可用持仓减少，总量不变")
    void reserveSharesFreezesPosition() {
        account.addPosition(SYMBOL, 500);

        account.reserveShares(SYMBOL, 300);

        assertEquals(200, account.getPosition(SYMBOL));
        assertEquals(300, account.getFrozenPosition(SYMBOL));
        assertEquals(500, account.getTotalPosition(SYMBOL));
    }

    @Test
    @DisplayName("可用持仓不足时不允许冻结（防超卖）")
    void reserveSharesRejectsOverSell() {
        account.addPosition(SYMBOL, 200);

        assertThrows(IllegalStateException.class, () -> account.reserveShares(SYMBOL, 300));
        assertEquals(200, account.getPosition(SYMBOL));
        assertEquals(0, account.getFrozenPosition(SYMBOL));
    }

    @Test
    @DisplayName("解冻持仓后可以重新卖出")
    void releaseSharesMakesThemSellableAgain() {
        account.addPosition(SYMBOL, 500);
        account.reserveShares(SYMBOL, 300);

        account.releaseShares(SYMBOL, 300);

        assertEquals(500, account.getPosition(SYMBOL));
        assertEquals(0, account.getFrozenPosition(SYMBOL));
    }

    @Test
    @DisplayName("冻结不影响总权益：挂单只是换个口袋，不是亏钱")
    void frozenAssetsStillCountInEquity() {
        account.addPosition(SYMBOL, 100);
        Map<String, BigDecimal> prices = Map.of(SYMBOL, new BigDecimal("175.50"));

        BigDecimal before = account.totalEquity(prices);
        account.reserveCash(new BigDecimal("50000.00"));
        account.reserveShares(SYMBOL, 100);
        BigDecimal after = account.totalEquity(prices);

        assertEquals(0, before.compareTo(after), "挂单前后总权益应该完全一致");
        assertMoney("117550.00", after); // 50000 可用 + 50000 冻结 + 100 股 x 175.50
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "金额应为 " + expected + "，实际为 " + actual.toPlainString());
    }
}
