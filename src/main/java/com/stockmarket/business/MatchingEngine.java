package com.stockmarket.business;

import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.OrderType;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.business.model.Trade;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * 撮合引擎（MatchingEngine）—— 业务层的核心组件。
 *
 * <p>严格按作业 4.2 的撮合算法实现：
 * <pre>
 * 对每一个提交的订单：
 *   1. 校验账户是否有足够的现金 / 股票
 *   2. 找到对侧队列（BUY 去找卖盘，SELL 去找买盘）
 *   3. 当订单仍有剩余数量时：
 *        a. 查看对侧最优订单
 *        b. 若价格可撮合（买价 &gt;= 卖价）：
 *             - 以对侧订单的价格执行成交     &lt;-- 核心规则，见下方 dealPrice
 *             - 更新数量与账户余额
 *             - 移除已完全成交的订单
 *             - 生成成交记录
 *        c. 否则停止撮合
 *   4. 若仍有剩余且是限价单：加入己方队列（挂单）
 *   5. 向所有智能体广播行情更新
 * </pre>
 *
 * <p><b>核心规则：成交价取「被动方」（先挂在订单簿里的那一方）的报价。</b>
 * 例如卖盘挂着 175.50，此时来了一笔「176.20 买 200 股」的订单，
 * 成交价是 <b>175.50</b>，不是 176.20。
 *
 * <p><b>它在三层里的位置：</b>业务层。它不自己保管订单簿（交给
 * {@link OrderRouter}），不自己保管账户（交给 {@link AccountManager}），
 * 也不负责落盘（交给数据层），只负责<b>规则</b>：
 * 怎么校验、什么价格能成交、钱和券怎么划转、什么时候广播。
 *
 * <p><b>线程安全：</b>按作业 4.4 要求，{@code submitOrder} 声明为
 * {@code synchronized}，保证同一时刻只有一个线程能修改订单簿。
 */
public class MatchingEngine {

    /** 订单路由器：股票代码 -> 订单簿 */
    private final OrderRouter router;

    /** 账户管理器 */
    private final AccountManager accountManager;

    /** 行情发布器 */
    private final MarketDataPublisher marketData;

    /** 全部成交流水，按发生顺序追加（引擎自己的审计副本） */
    private final List<Trade> tradeLog = new ArrayList<>();

    /** 订单编号分配器 */
    private long nextOrderId = 1L;

    /** 时间序号分配器：保证先提交的订单序号更小 */
    private long nextSequence = 1L;

    /** 成交序号分配器 */
    private long nextTradeSequence = 1L;

    /**
     * 创建撮合引擎，并为每只股票初始化一个<b>独立</b>的订单簿。
     *
     * @param symbols 股票代码集合，例如 ["AAPL", "GOOGL", "TSLA"]
     */
    public MatchingEngine(Collection<String> symbols) {
        this(symbols, new MarketDataPublisher());
    }

    /** 允许外部传入行情发布器，便于界面或智能体提前订阅 */
    public MatchingEngine(Collection<String> symbols, MarketDataPublisher marketData) {
        this.router = new OrderRouter(symbols);
        this.accountManager = new AccountManager();
        this.marketData = marketData == null ? new MarketDataPublisher() : marketData;
    }

    // ------------------------------------------------------------------
    // 组件访问（把内部协作对象暴露出来，便于表示层订阅与查询）
    // ------------------------------------------------------------------

    public OrderRouter router() {
        return router;
    }

    public AccountManager accountManager() {
        return accountManager;
    }

    public MarketDataPublisher marketData() {
        return marketData;
    }

    // ------------------------------------------------------------------
    // 注册与查询
    // ------------------------------------------------------------------

    /** 注册一个智能体账户 */
    public void registerAccount(Account account) {
        accountManager.register(account);
    }

    public Account getAccount(String ownerId) {
        return accountManager.find(ownerId);
    }

    public OrderBook getBook(String symbol) {
        return router.book(symbol);
    }

    public Set<String> getSymbols() {
        return router.symbols();
    }

    /** 全部成交流水（只读视图） */
    public List<Trade> getTradeLog() {
        return Collections.unmodifiableList(tradeLog);
    }

    public int getTradeCount() {
        return tradeLog.size();
    }

    // ------------------------------------------------------------------
    // 核心：提交订单并撮合
    // ------------------------------------------------------------------

    /** 提交一张限价单（最常用的重载，省去写 OrderType.LIMIT） */
    public SubmitResult submitOrder(String ownerId, String symbol, Side side,
                                    BigDecimal price, int quantity) {
        return submitOrder(ownerId, symbol, side, OrderType.LIMIT, price, quantity);
    }

    /**
     * 提交订单并立即尝试撮合。整个过程在同一个锁内完成，保证原子性。
     *
     * @return 撮合结果（订单最终状态 + 本次新产生的成交列表）
     * @throws IllegalArgumentException 账户或股票代码不存在
     * @throws IllegalStateException    资金不足或持仓不足（步骤 1 的校验）
     */
    public synchronized SubmitResult submitOrder(String ownerId, String symbol, Side side,
                                                 OrderType type, BigDecimal price, int quantity) {
        // 账户归 AccountManager 管，订单簿归 OrderRouter 管，引擎只拿结果
        Account account = accountManager.require(ownerId);
        OrderBook book = router.require(symbol);

        if (type != OrderType.LIMIT) {
            throw new UnsupportedOperationException("当前阶段仅支持限价单（LIMIT），市价单属于进阶功能");
        }

        // 分配编号与时间序号。因为整个方法被 synchronized 保护，
        // 所以序号一定和订单到达顺序严格一致，「时间优先」才有意义。
        Order incoming = new Order(nextOrderId++, ownerId, symbol, side, type,
                price, quantity, nextSequence++);

        // ---------- 步骤 1：校验资金 / 持仓 ----------
        checkFunds(account, incoming);

        List<Trade> trades = new ArrayList<>();
        Side opposite = side.opposite();

        // ---------- 步骤 2 与 3：找到对侧队列，循环撮合 ----------
        while (incoming.getRemaining() > 0) {
            Order resting = book.peekBest(opposite);      // 3.a 对侧最优订单
            if (resting == null) {
                break;                                    // 对侧已无订单
            }
            if (!canMatch(incoming, resting)) {
                break;                                    // 3.c 价格不满足，停止撮合
            }

            int tradedQuantity = Math.min(incoming.getRemaining(), resting.getRemaining());
            BigDecimal dealPrice = resting.getPrice();    // ★ 3.b 以被动方的价格成交

            // 3.b 更新数量与账户余额
            Account buyer = (side == Side.BUY) ? account : counterpartyOf(resting);
            Account seller = (side == Side.BUY) ? counterpartyOf(resting) : account;
            settle(buyer, seller, symbol, dealPrice, tradedQuantity);

            incoming.fill(tradedQuantity);
            resting.fill(tradedQuantity);

            // 3.b 移除已完全成交的订单
            if (resting.isFilled()) {
                book.remove(resting);
            }

            // 3.b 生成成交记录
            Trade trade = new Trade(
                    nextTradeSequence++, symbol,
                    side == Side.BUY ? incoming.getId() : resting.getId(),
                    side == Side.BUY ? resting.getId() : incoming.getId(),
                    buyer.getOwnerId(), seller.getOwnerId(),
                    dealPrice, tradedQuantity);
            trades.add(trade);
            tradeLog.add(trade);

            // ---------- 步骤 5：广播行情（每成交一笔立刻广播一次） ----------
            marketData.publish(new MarketDataPublisher.MarketDataEvent(
                    symbol, dealPrice, trade.getSequence(), tradedQuantity));
        }

        // ---------- 步骤 4：仍有剩余的限价单，挂进己方队列 ----------
        if (incoming.getRemaining() > 0) {
            book.add(incoming);
        }

        return new SubmitResult(incoming, trades);
    }

    // ------------------------------------------------------------------
    // 内部辅助方法
    // ------------------------------------------------------------------

    /** 取对手方账户；账户表里没有说明数据不一致，必须当场暴露 */
    private Account counterpartyOf(Order resting) {
        Account account = accountManager.find(resting.getOwnerId());
        if (account == null) {
            throw new IllegalStateException(
                    "订单簿里存在未知账户的挂单：" + resting.getOwnerId() + "，数据已不一致");
        }
        return account;
    }

    /** 步骤 1：买入校验现金是否够（按限价估算上限），卖出校验持仓是否够 */
    private void checkFunds(Account account, Order order) {
        if (order.getSide() == Side.BUY) {
            BigDecimal required = order.getPrice().multiply(BigDecimal.valueOf(order.getQuantity()));
            if (account.getCash().compareTo(required) < 0) {
                throw new IllegalStateException(
                        "账户 " + account.getOwnerId() + " 余额不足：本单最多需要 "
                                + Money.fmt(required) + "，可用现金 " + Money.fmt(account.getCash()));
            }
        } else {
            int held = account.getPosition(order.getSymbol());
            if (held < order.getQuantity()) {
                throw new IllegalStateException(
                        "账户 " + account.getOwnerId() + " 持仓不足：要卖 " + order.getSymbol()
                                + " " + order.getQuantity() + " 股，实际持有 " + held + " 股");
            }
        }
    }

    /**
     * 判断新订单与对侧订单的价格是否可撮合。
     * 买单：买价 &gt;= 卖价； 卖单：卖价 &lt;= 买价。
     * 注意用 {@code compareTo} 而不是 {@code ==}，因为 BigDecimal 是对象，
     * {@code ==} 比较的是引用地址，不是数值。
     */
    private boolean canMatch(Order incoming, Order resting) {
        int cmp = incoming.getPrice().compareTo(resting.getPrice());
        return incoming.getSide() == Side.BUY ? cmp >= 0 : cmp <= 0;
    }

    /** 资金与持仓的划转：买方付钱拿股票，卖方给股票收钱 */
    private void settle(Account buyer, Account seller, String symbol,
                        BigDecimal price, int quantity) {
        BigDecimal amount = price.multiply(BigDecimal.valueOf(quantity));
        buyer.withdraw(amount);
        seller.deposit(amount);
        buyer.addPosition(symbol, quantity);
        seller.reducePosition(symbol, quantity);
    }
}
