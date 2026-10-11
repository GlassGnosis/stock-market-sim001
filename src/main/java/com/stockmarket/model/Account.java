package com.stockmarket.model;

import com.stockmarket.util.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 账户（Account）—— 一个智能体的「钱包 + 持仓表」。
 *
 * <p>对应作业 4.3 资金管理：
 * <ul>
 *   <li>买入：现金减少，持仓增加</li>
 *   <li>卖出：现金增加，持仓减少</li>
 *   <li>总权益 = 现金 + Σ(持仓数量 x 最新价)</li>
 *   <li>收益率 = (权益 - 初始资金) / 初始资金</li>
 * </ul>
 *
 * <p><b>为什么每个方法都加 synchronized？</b>
 * 作业 4.4 明确要求「账户操作（现金/持仓）必须保证线程安全」。
 * 多个智能体线程可能同时调用同一个账户，加锁可以避免两个人同时读到
 * 相同的余额、各自扣款成功（这就是「竞态条件」）。
 * 这里先在方法级别加锁；到多线程阶段还会进一步优化锁的粒度。
 */
public class Account {

    /** 账户标识（智能体名字） */
    private final String ownerId;

    /** 初始资金，用于计算收益率 */
    private final BigDecimal initialBalance;

    /** 当前可用现金 */
    private BigDecimal cash;

    /** 持仓表：股票代码 -> 持股数量。用 LinkedHashMap 保证打印顺序稳定 */
    private final Map<String, Integer> positions = new LinkedHashMap<>();

    public Account(String ownerId, BigDecimal initialBalance) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new IllegalArgumentException("账户标识不能为空");
        }
        if (initialBalance == null || initialBalance.signum() < 0) {
            throw new IllegalArgumentException("初始资金不能为负数");
        }
        this.ownerId = ownerId;
        this.initialBalance = initialBalance;
        this.cash = initialBalance;
    }

    // ------------------------------------------------------------------
    // 资金操作
    // ------------------------------------------------------------------

    /** 入金：卖出成交后收到货款 */
    public synchronized void deposit(BigDecimal amount) {
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("入金金额不能为负数");
        }
        cash = cash.add(amount);
    }

    /**
     * 出金：买入成交后支付货款。
     *
     * @throws IllegalStateException 余额不足时抛出（这就是「校验」）
     */
    public synchronized void withdraw(BigDecimal amount) {
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("出金金额不能为负数");
        }
        if (cash.compareTo(amount) < 0) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 余额不足：需要 " + Money.fmt(amount)
                            + "，可用 " + Money.fmt(cash));
        }
        cash = cash.subtract(amount);
    }

    // ------------------------------------------------------------------
    // 持仓操作
    // ------------------------------------------------------------------

    /** 增加持仓（买入成交后调用） */
    public synchronized void addPosition(String symbol, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("增加的持仓数量必须大于 0");
        }
        positions.merge(symbol, quantity, Integer::sum);
    }

    /**
     * 减少持仓（卖出成交后调用）。
     *
     * @throws IllegalStateException 持仓不足时抛出
     */
    public synchronized void reducePosition(String symbol, int quantity) {
        int held = positions.getOrDefault(symbol, 0);
        if (held < quantity) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 持有 " + symbol + " 数量不足：需要 " + quantity
                            + "，实际持有 " + held);
        }
        if (held == quantity) {
            positions.remove(symbol);
        } else {
            positions.put(symbol, held - quantity);
        }
    }

    /** 查询某只股票的持仓数量 */
    public synchronized int getPosition(String symbol) {
        return positions.getOrDefault(symbol, 0);
    }

    public synchronized BigDecimal getCash() {
        return cash;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public BigDecimal getInitialBalance() {
        return initialBalance;
    }

    // ------------------------------------------------------------------
    // 绩效指标
    // ------------------------------------------------------------------

    /**
     * 总权益 = 现金 + Σ(持仓数量 x 最新价)。
     *
     * @param lastPrices 各股票的最新价，例如 {"AAPL": 175.50}
     */
    public synchronized BigDecimal totalEquity(Map<String, BigDecimal> lastPrices) {
        BigDecimal equity = cash;
        for (Map.Entry<String, Integer> entry : positions.entrySet()) {
            BigDecimal price = lastPrices.get(entry.getKey());
            if (price == null) {
                continue; // 没有报价的仓位暂时不计入
            }
            equity = equity.add(price.multiply(BigDecimal.valueOf(entry.getValue())));
        }
        return equity;
    }

    /** 收益率 = (权益 - 初始资金) / 初始资金 */
    public synchronized BigDecimal returnRate(Map<String, BigDecimal> lastPrices) {
        if (initialBalance.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return totalEquity(lastPrices).subtract(initialBalance)
                .divide(initialBalance, 6, RoundingMode.HALF_UP);
    }

    /** 持仓明细文本，用于打印 */
    public synchronized String positionsAsText() {
        if (positions.isEmpty()) {
            return "无持仓";
        }
        StringBuilder sb = new StringBuilder();
        positions.forEach((symbol, qty) ->
                sb.append(symbol).append(" x ").append(qty).append(" 股  "));
        return sb.toString().trim();
    }
}
