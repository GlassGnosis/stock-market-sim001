package com.stockmarket.business.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 账户（Account）—— 一个交易者的「钱包 + 持仓表」。
 *
 * <p>对应作业 4.3 资金管理与第 11 周「余额管理」：
 * <ul>
 *   <li>买入：可用现金减少，持仓增加</li>
 *   <li>卖出：可用现金增加，持仓减少</li>
 *   <li>总权益 = 现金（含冻结）+ Σ(持仓总量 x 最新价)</li>
 * </ul>
 *
 * <p><b>为什么要把钱和券拆成「可用 / 冻结」两本账？</b>
 * 挂单只是「我愿意按这个价买」，钱还没真花出去，但也不能再拿去下别的单，
 * 否则同一笔钱能挂十张单，一成交就穿仓。所以挂单时把资金从「可用」挪到「冻结」，
 * 成交时从「冻结」扣掉，撤单时再挪回「可用」。这就是真实券商的做法。
 *
 * <p>四个桶：可用现金、冻结现金、可用持仓、冻结持仓。
 * 总资产 = 可用现金 + 冻结现金 + (可用持仓 + 冻结持仓) x 最新价，
 * 冻结只是「换个口袋放」，不影响总资产。
 *
 * <p>所有方法都加 synchronized：作业 4.4 要求账户操作必须线程安全。
 */
public class Account {

    /** 账户标识（交易者名字） */
    private final String ownerId;

    /** 初始资金，用于计算收益率 */
    private final BigDecimal initialBalance;

    /** 可用现金：还能拿去买股票的钱 */
    private BigDecimal cash;

    /** 冻结现金：挂着的买单占用的钱，撤单或成交前不能动 */
    private BigDecimal frozenCash = BigDecimal.ZERO;

    /** 可用持仓：股票代码 -> 可卖数量。用 LinkedHashMap 保证打印顺序稳定 */
    private final Map<String, Integer> positions = new LinkedHashMap<>();

    /** 冻结持仓：挂着的卖单占用的股数 */
    private final Map<String, Integer> frozenPositions = new LinkedHashMap<>();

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
    // 一、现金：入金 / 出金 / 冻结 / 解冻 / 成交付款
    // ------------------------------------------------------------------

    /** 入金：卖出成交后收到货款 */
    public synchronized void deposit(BigDecimal amount) {
        requirePositive(amount, "入金金额");
        cash = cash.add(amount);
    }

    /**
     * 从可用现金里支出（不经过撮合的支出，例如开盘建仓扣成本）。
     *
     * @throws IllegalStateException 可用余额不足
     */
    public synchronized void withdraw(BigDecimal amount) {
        requirePositive(amount, "出金金额");
        if (cash.compareTo(amount) < 0) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 余额不足：需要 " + Money.fmt(amount)
                            + "，可用 " + Money.fmt(cash));
        }
        cash = cash.subtract(amount);
    }

    /**
     * 冻结：下单时把「预计最多要花的钱」从可用挪到冻结。
     *
     * @throws IllegalStateException 可用余额不足（这就是「买不起就别下单」的拦截点）
     */
    public synchronized void reserveCash(BigDecimal amount) {
        requirePositive(amount, "冻结金额");
        if (cash.compareTo(amount) < 0) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 可用余额不足：本单最多需要 " + Money.fmt(amount)
                            + "，可用 " + Money.fmt(cash)
                            + (frozenCash.signum() > 0 ? "，另有 " + Money.fmt(frozenCash) + " 已冻结" : ""));
        }
        cash = cash.subtract(amount);
        frozenCash = frozenCash.add(amount);
    }

    /** 解冻：撤单时把冻结的钱原路退回可用 */
    public synchronized void releaseCash(BigDecimal amount) {
        requirePositive(amount, "解冻金额");
        if (frozenCash.compareTo(amount) < 0) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 冻结资金不足：要解冻 " + Money.fmt(amount)
                            + "，实际冻结 " + Money.fmt(frozenCash));
        }
        frozenCash = frozenCash.subtract(amount);
        cash = cash.add(amount);
    }

    /**
     * 成交付款：从冻结里扣掉这笔成交占用的额度，并把「多冻的差价」退回可用。
     *
     * <p>为什么要退差价？买单是按<b>自己的限价</b>冻结的（比如 176.00），
     * 实际成交价可能更低（175.50），多冻的 0.50 必须还给账户，
     * 否则这部分钱会一直卡在冻结里，越交易越少。
     *
     * @param frozenAmount 这张订单为本次成交量预留的金额（限价 x 数量）
     * @param actualAmount 实际成交金额（成交价 x 数量）
     */
    public synchronized void payFromFrozen(BigDecimal frozenAmount, BigDecimal actualAmount) {
        requirePositive(frozenAmount, "冻结额度");
        requirePositive(actualAmount, "成交金额");
        if (frozenCash.compareTo(frozenAmount) < 0) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 冻结资金不足：需要 " + Money.fmt(frozenAmount)
                            + "，实际冻结 " + Money.fmt(frozenCash));
        }
        frozenCash = frozenCash.subtract(frozenAmount);
        // 退回多冻的差额；成交价不高于限价，所以这里通常 >= 0
        cash = cash.add(frozenAmount.subtract(actualAmount));
    }

    // ------------------------------------------------------------------
    // 二、持仓：增加 / 减少 / 冻结 / 解冻 / 交割
    // ------------------------------------------------------------------

    /** 增加可用持仓（买入成交后调用） */
    public synchronized void addPosition(String symbol, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("增加的持仓数量必须大于 0");
        }
        positions.merge(symbol, quantity, Integer::sum);
    }

    /**
     * 减少可用持仓（不经过撮合的减少）。
     *
     * @throws IllegalStateException 可用持仓不足
     */
    public synchronized void reducePosition(String symbol, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("减少的持仓数量必须大于 0");
        }
        int held = positions.getOrDefault(symbol, 0);
        if (held < quantity) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 持有 " + symbol + " 数量不足：需要 " + quantity
                            + "，实际可用 " + held);
        }
        moveShares(positions, symbol, held - quantity);
    }

    /**
     * 冻结股票：下卖单时把股数从可用挪到冻结。
     *
     * @throws IllegalStateException 可用持仓不足（防止超卖）
     */
    public synchronized void reserveShares(String symbol, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("冻结股数必须大于 0");
        }
        int held = positions.getOrDefault(symbol, 0);
        int alreadyFrozen = frozenPositions.getOrDefault(symbol, 0);
        if (held < quantity) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 持仓不足：要卖 " + symbol + " " + quantity
                            + " 股，实际可用 " + held + " 股"
                            + (alreadyFrozen > 0 ? "（另有 " + alreadyFrozen + " 股已挂单冻结）" : ""));
        }
        moveShares(positions, symbol, held - quantity);
        frozenPositions.merge(symbol, quantity, Integer::sum);
    }

    /** 解冻股票：撤单时把冻结的股数退回可用 */
    public synchronized void releaseShares(String symbol, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("解冻股数必须大于 0");
        }
        int frozen = frozenPositions.getOrDefault(symbol, 0);
        if (frozen < quantity) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 冻结持仓不足：要解冻 " + quantity
                            + " 股 " + symbol + "，实际冻结 " + frozen + " 股");
        }
        moveShares(frozenPositions, symbol, frozen - quantity);
        positions.merge(symbol, quantity, Integer::sum);
    }

    /** 交割：卖出的股票从冻结里扣掉，交给买方 */
    public synchronized void deliverFromFrozen(String symbol, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("交割股数必须大于 0");
        }
        int frozen = frozenPositions.getOrDefault(symbol, 0);
        if (frozen < quantity) {
            throw new IllegalStateException(
                    "账户 " + ownerId + " 冻结持仓不足：要交割 " + quantity
                            + " 股 " + symbol + "，实际冻结 " + frozen + " 股");
        }
        moveShares(frozenPositions, symbol, frozen - quantity);
    }

    // ------------------------------------------------------------------
    // 三、查询
    // ------------------------------------------------------------------

    /** 可用现金（下单校验、界面显示默认看这个） */
    public synchronized BigDecimal getCash() {
        return cash;
    }

    /** 冻结现金（挂单占用） */
    public synchronized BigDecimal getFrozenCash() {
        return frozenCash;
    }

    /** 现金总额 = 可用 + 冻结 */
    public synchronized BigDecimal getTotalCash() {
        return cash.add(frozenCash);
    }

    /** 可用持仓（能卖的） */
    public synchronized int getPosition(String symbol) {
        return positions.getOrDefault(symbol, 0);
    }

    /** 冻结持仓（挂卖单占用的） */
    public synchronized int getFrozenPosition(String symbol) {
        return frozenPositions.getOrDefault(symbol, 0);
    }

    /** 持仓总量 = 可用 + 冻结 */
    public synchronized int getTotalPosition(String symbol) {
        return getPosition(symbol) + getFrozenPosition(symbol);
    }

    public String getOwnerId() {
        return ownerId;
    }

    public BigDecimal getInitialBalance() {
        return initialBalance;
    }

    // ------------------------------------------------------------------
    // 四、绩效指标
    // ------------------------------------------------------------------

    /**
     * 总权益 = 现金（含冻结）+ Σ(持仓总量 x 最新价)。
     *
     * <p>注意用的是「总量」而不是「可用」：挂着的买单和卖单也是你的资产，
     * 只是暂时动不了。如果只算可用，一挂单权益就会莫名其妙掉一截。
     *
     * @param lastPrices 各股票的最新价，例如 {"AAPL": 175.50}
     */
    public synchronized BigDecimal totalEquity(Map<String, BigDecimal> lastPrices) {
        BigDecimal equity = getTotalCash();
        for (Map.Entry<String, Integer> entry : totalPositions().entrySet()) {
            BigDecimal price = lastPrices.get(entry.getKey());
            if (price == null) {
                continue;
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

    /** 持仓明细文本，用于打印；有冻结时会在后面标出来 */
    public synchronized String positionsAsText() {
        Map<String, Integer> total = totalPositions();
        if (total.isEmpty()) {
            return "无持仓";
        }
        StringBuilder sb = new StringBuilder();
        total.forEach((symbol, qty) -> {
            sb.append(symbol).append(" x ").append(qty).append(" 股");
            int frozen = frozenPositions.getOrDefault(symbol, 0);
            if (frozen > 0) {
                sb.append("（其中 ").append(frozen).append(" 股挂单冻结）");
            }
            sb.append("  ");
        });
        return sb.toString().trim();
    }

    /** 把可用和冻结两个持仓表合并成「总量」，只用于展示和估值 */
    private Map<String, Integer> totalPositions() {
        Map<String, Integer> total = new LinkedHashMap<>(positions);
        frozenPositions.forEach((symbol, qty) -> total.merge(symbol, qty, Integer::sum));
        return total;
    }

    /** 两个持仓表共用的「改写数量，减到 0 就删掉这一项」 */
    private static void moveShares(Map<String, Integer> table, String symbol, int left) {
        if (left <= 0) {
            table.remove(symbol);
        } else {
            table.put(symbol, left);
        }
    }

    private static void requirePositive(BigDecimal amount, String what) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException(what + "必须大于 0");
        }
    }
}
