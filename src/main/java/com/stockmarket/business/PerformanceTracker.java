package com.stockmarket.business;

import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Trade;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 绩效跟踪器（PerformanceTracker）—— 业务层组件之一。
 *
 * <p><b>职责：计算作业 6.2 要求的四个绩效指标。</b>
 * <ul>
 *   <li><b>总权益</b> = 现金 + Σ(持仓 × 最新价)</li>
 *   <li><b>收益率</b> = (总权益 − 初始资金) / 初始资金</li>
 *   <li><b>胜率</b> = 盈利平仓笔数 / 平仓总笔数</li>
 *   <li><b>最大回撤</b> = 权益从峰值跌到谷底的最大跌幅比例</li>
 * </ul>
 *
 * <p><b>为什么从 Account 里搬出来？</b>
 * 之前总权益和收益率写在 {@link Account} 上，那是“账户自己算自己的钱”，
 * 属于账户的职责；但胜率、最大回撤是<b>跨越多笔交易、跨越时间</b>的统计，
 * 需要一个独立对象持有历史状态。作业文档把它单列为业务层组件，正是这个原因。
 *
 * <p><b>胜率怎么算的？</b>
 * 只在“卖出成交”时判定一次盈亏：拿成交价和该账户该股票的<b>持仓平均成本</b>比，
 * 高于成本算赢，否则算输。买入不判定——买入只是建仓，还没兑现。
 *
 * <p><b>最大回撤怎么算的？</b>
 * 每轮结算时记一次权益快照（{@link #snapshot}），维护历史峰值，
 * 回撤 = (峰值 − 当前值) / 峰值，取所有快照里的最大值。
 */
public class PerformanceTracker {

    /** 每账户每股票的总成本（用于算平均成本） */
    private final Map<String, Map<String, BigDecimal>> costBasis = new LinkedHashMap<>();

    /** 每账户每股票的持仓数量（只统计通过成交产生的部分） */
    private final Map<String, Map<String, Integer>> trackedQuantity = new LinkedHashMap<>();

    /** 盈利 / 亏损 / 平仓笔数 */
    private final Map<String, Integer> wins = new LinkedHashMap<>();
    private final Map<String, Integer> losses = new LinkedHashMap<>();

    /** 历史权益峰值 */
    private final Map<String, BigDecimal> peakEquity = new LinkedHashMap<>();

    /** 最大回撤比例（0.08 表示 8%） */
    private final Map<String, BigDecimal> maxDrawdown = new LinkedHashMap<>();

    // ------------------------------------------------------------------
    // 一、成交驱动的统计
    // ------------------------------------------------------------------

    /**
     * 登记开盘前的底仓（不经过撮合的持仓）。
     *
     * <p>为什么需要这个方法？账户里的预置持仓是直接 {@code addPosition} 加上去的，
     * 没有成交记录，也就没有成本。如果不补登记，等到卖出时追踪器不知道
     * “这份持仓是多少钱买的”，胜率就永远算不出来（一直是 0）。
     *
     * @param ownerId 账户标识
     * @param symbol  股票代码
     * @param quantity 持仓数量
     * @param unitCost 单位成本价（建仓价）
     */
    public void registerOpeningPosition(String ownerId, String symbol, int quantity, BigDecimal unitCost) {
        if (quantity <= 0 || unitCost == null) {
            return;
        }
        addCost(ownerId, symbol, unitCost.multiply(BigDecimal.valueOf(quantity)), quantity);
    }

    /**
     * 收到一笔成交时调用，更新成本基准与胜负计数。
     *
     * @param trade 成交记录
     */
    public void onTrade(Trade trade) {
        String buyer = trade.getBuyerId();
        String seller = trade.getSellerId();
        String symbol = trade.getSymbol();
        BigDecimal price = trade.getPrice();
        int quantity = trade.getQuantity();
        BigDecimal amount = trade.amount();

        // 买方：累加成本
        addCost(buyer, symbol, amount, quantity);

        // 卖方：先按平均成本判定盈亏，再减少持仓
        BigDecimal cost = costOf(seller, symbol);
        int held = quantityOf(seller, symbol);
        if (held > 0 && cost != null) {
            BigDecimal averageCost = cost.divide(BigDecimal.valueOf(held), 6, RoundingMode.HALF_UP);
            if (price.compareTo(averageCost) >= 0) {
                wins.merge(seller, 1, Integer::sum);
            } else {
                losses.merge(seller, 1, Integer::sum);
            }
            reduceCost(seller, symbol, averageCost, quantity);
        }
    }

    // ------------------------------------------------------------------
    // 二、权益与收益率
    // ------------------------------------------------------------------

    /** 总权益 = 现金 + Σ(持仓 × 最新价)，直接委托给账户，避免两套算法不一致 */
    public BigDecimal totalEquity(Account account, Map<String, BigDecimal> lastPrices) {
        return account.totalEquity(lastPrices);
    }

    /** 收益率 = (总权益 − 初始资金) / 初始资金 */
    public BigDecimal returnRate(Account account, Map<String, BigDecimal> lastPrices) {
        return account.returnRate(lastPrices);
    }

    // ------------------------------------------------------------------
    // 三、胜率与最大回撤
    // ------------------------------------------------------------------

    /** 胜率，返回 0~1 之间的小数；没有平仓记录时返回 0 */
    public BigDecimal winRate(String ownerId) {
        int win = wins.getOrDefault(ownerId, 0);
        int lose = losses.getOrDefault(ownerId, 0);
        int total = win + lose;
        if (total == 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(win).divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
    }

    /** 平仓笔数 */
    public int closedTrades(String ownerId) {
        return wins.getOrDefault(ownerId, 0) + losses.getOrDefault(ownerId, 0);
    }

    /** 最大回撤比例，返回 0~1 之间的小数 */
    public BigDecimal maxDrawdownRate(String ownerId) {
        return maxDrawdown.getOrDefault(ownerId, BigDecimal.ZERO);
    }

    /**
     * 记录一次权益快照：更新峰值，并看看当前是不是新的最大回撤点。
     *
     * <p>在模拟里应该在每个 tick（或每轮结算）调用一次；
     * 调用得越密，最大回撤算得越准。
     */
    public void snapshot(Collection<Account> accounts, Map<String, BigDecimal> lastPrices) {
        for (Account account : accounts) {
            String owner = account.getOwnerId();
            BigDecimal equity = account.totalEquity(lastPrices);

            BigDecimal peak = peakEquity.get(owner);
            if (peak == null || equity.compareTo(peak) > 0) {
                peakEquity.put(owner, equity);
                peak = equity;
            }
            if (peak.signum() > 0) {
                BigDecimal drawdown = peak.subtract(equity)
                        .divide(peak, 6, RoundingMode.HALF_UP);
                BigDecimal previous = maxDrawdown.getOrDefault(owner, BigDecimal.ZERO);
                if (drawdown.compareTo(previous) > 0) {
                    maxDrawdown.put(owner, drawdown);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 四、排名
    // ------------------------------------------------------------------

    /**
     * 按收益率从高到低排名。
     *
     * @return 每个元素是 {账户, 收益率百分比字符串, 胜率百分比字符串, 回撤百分比字符串}
     */
    public List<String[]> ranking(Collection<Account> accounts, Map<String, BigDecimal> lastPrices) {
        List<Account> sorted = new ArrayList<>(accounts);
        sorted.sort((a, b) -> returnRate(b, lastPrices).compareTo(returnRate(a, lastPrices)));

        List<String[]> rows = new ArrayList<>();
        for (Account account : sorted) {
            rows.add(new String[]{
                    account.getOwnerId(),
                    percent(returnRate(account, lastPrices)),
                    percent(winRate(account.getOwnerId())),
                    percent(maxDrawdownRate(account.getOwnerId()))
            });
        }
        return rows;
    }

    /** 把 0.0834 转成 "8.34"（不带百分号，交给调用方决定怎么显示） */
    public static String percent(BigDecimal ratio) {
        return ratio.multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    // ------------------------------------------------------------------
    // 内部：成本基准维护
    // ------------------------------------------------------------------

    private void addCost(String ownerId, String symbol, BigDecimal amount, int quantity) {
        costOf(ownerId).merge(symbol, amount, BigDecimal::add);
        quantityOf(ownerId).merge(symbol, quantity, Integer::sum);
    }

    private void reduceCost(String ownerId, String symbol, BigDecimal averageCost, int quantity) {
        BigDecimal cost = costOf(ownerId).get(symbol);
        int held = quantityOf(ownerId).get(symbol);
        if (cost == null || held <= 0) {
            return;
        }
        BigDecimal removed = averageCost.multiply(BigDecimal.valueOf(quantity));
        BigDecimal left = cost.subtract(removed);
        int leftQuantity = held - quantity;
        if (leftQuantity <= 0 || left.signum() <= 0) {
            costOf(ownerId).remove(symbol);
            quantityOf(ownerId).remove(symbol);
        } else {
            costOf(ownerId).put(symbol, left);
            quantityOf(ownerId).put(symbol, leftQuantity);
        }
    }

    private Map<String, BigDecimal> costOf(String ownerId) {
        return costBasis.computeIfAbsent(ownerId, k -> new LinkedHashMap<>());
    }

    private Map<String, Integer> quantityOf(String ownerId) {
        return trackedQuantity.computeIfAbsent(ownerId, k -> new LinkedHashMap<>());
    }

    private BigDecimal costOf(String ownerId, String symbol) {
        return costBasis.getOrDefault(ownerId, Map.of()).get(symbol);
    }

    private int quantityOf(String ownerId, String symbol) {
        return trackedQuantity.getOrDefault(ownerId, Map.of()).getOrDefault(symbol, 0);
    }
}
