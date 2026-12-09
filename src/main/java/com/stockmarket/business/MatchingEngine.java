package com.stockmarket.business;

import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.BookSnapshot;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;


public class MatchingEngine {

    /** 订单路由器：股票代码 -> 订单簿 */
    private final OrderRouter router;

    /** 账户管理器 */
    private final AccountManager accountManager;

    /** 行情发布器 */
    private final MarketDataPublisher marketData;

    /** 全部成交流水，按发生顺序追加（引擎自己的审计副本） */
    private final List<Trade> tradeLog = new ArrayList<>();

    /** 本次运行提交过的全部订单（含已成交、已撤销），收盘时统一落盘 */
    private final List<Order> allOrders = new ArrayList<>();

    /** 还挂在订单簿里的订单：订单编号 -> 订单，撤单时用它快速定位 */
    private final Map<Long, Order> liveOrders = new LinkedHashMap<>();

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

    /**
     * 最近 N 笔成交的<b>快照</b>。
     *
     * <p>和 {@code getTradeLog()} 的区别：那个返回的是内部列表的只读视图，
     * 边遍历边有新成交就会抛并发修改异常。界面每隔几十毫秒刷一次，
     * 和多线程下的智能体同时跑，必须复制一份出来再遍历。
     */
    public synchronized List<Trade> recentTrades(int limit) {
        int size = tradeLog.size();
        if (limit <= 0 || size == 0) {
            return List.of();
        }
        int from = Math.max(0, size - limit);
        return List.copyOf(tradeLog.subList(from, size));
    }

    /**
     * 取一只股票的盘口快照（前 N 档 + 最新价 + 价差）。
     *
     * <p>界面只调这一个方法，不直接碰 {@code OrderBook}——
     * 撮合引擎的锁顺手把「读盘口」和「改盘口」隔开了。
     *
     * @param symbol 股票代码
     * @param levels 买卖两侧各取前几档
     */
    public synchronized BookSnapshot snapshot(String symbol, int levels) {
        OrderBook book = router.require(symbol);
        return new BookSnapshot(symbol,
                book.depth(Side.SELL, levels),
                book.depth(Side.BUY, levels),
                marketData.lastPrice(symbol),
                book.spread());
    }

    /** 全部股票的最新价（只读副本） */
    public synchronized Map<String, BigDecimal> lastPrices() {
        return marketData.lastPrices();
    }

    /**
     * 某只股票的最新成交价。
     *
     * @param symbol 股票代码
     * @return 从未成交过时返回 null
     */
    public synchronized BigDecimal lastPrice(String symbol) {
        return marketData.lastPrice(symbol);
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
     * @param ownerId  下单账户的 ID
     * @param symbol   股票代码
     * @param side     买入还是卖出
     * @param type     订单类型，当前只支持限价单 LIMIT
     * @param price    限价，要求大于 0
     * @param quantity 委托股数，要求大于 0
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

        // ---------- 步骤 1：校验资金 / 持仓，并把钱或券冻结起来 ----------
        checkFunds(account, incoming);
        reserve(account, incoming);
        allOrders.add(incoming);

        List<Trade> trades = new ArrayList<>();
        Side opposite = side.opposite();

        // ---------- 步骤 2 与 3：找到对侧队列，循环撮合 ----------
        while (incoming.getRemaining() > 0) {
            // 3.a 取对侧最优订单；跳过自己挂的单，防止左手倒右手
            Order resting = book.peekBestExcluding(opposite, ownerId);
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
            // 买方为这笔成交预留的单价：就是买方自己那张订单的限价
            BigDecimal buyerReservedUnit = (side == Side.BUY) ? incoming.getPrice() : resting.getPrice();
            settle(buyer, seller, symbol, dealPrice, tradedQuantity, buyerReservedUnit);

            incoming.fill(tradedQuantity);
            resting.fill(tradedQuantity);

            // 3.b 移除已完全成交的订单
            if (resting.isFilled()) {
                book.remove(resting);
                liveOrders.remove(resting.getId());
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
        // 注意：剩余部分对应的资金/持仓保持冻结状态，撤单时才解冻
        if (incoming.getRemaining() > 0) {
            book.add(incoming);
            liveOrders.put(incoming.getId(), incoming);
        }

        return new SubmitResult(incoming, trades);
    }

    // ------------------------------------------------------------------
    // 撤单
    // ------------------------------------------------------------------

    /**
     * 撤销一张还挂在订单簿里的订单，并解冻它占用的资金或持仓。
     *
     * <p>步骤和下单正好相反：先从订单簿里摘掉 → 再把冻结的钱/券退回可用 → 最后改状态。
     * 三步都在同一把锁里，撤单和成交不会互相插队。
     *
     * @param orderId 订单编号（下单回执里的 {@code order.getId()}）
     * @return 被撤销的订单
     * @throws IllegalArgumentException 订单不存在，或已经成交/撤销过了
     */
    public synchronized Order cancelOrder(long orderId) {
        Order order = liveOrders.get(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在或已经结束，无法撤销：#" + orderId);
        }
        if (!order.isActive()) {
            throw new IllegalArgumentException("订单 #" + orderId
                    + " 当前状态是 " + order.getStatus() + "，不能撤销");
        }

        Account account = accountManager.require(order.getOwnerId());
        OrderBook book = router.require(order.getSymbol());

        book.remove(order);

        int remaining = order.getRemaining();
        if (order.getSide() == Side.BUY) {
            account.releaseCash(order.getPrice().multiply(BigDecimal.valueOf(remaining)));
        } else {
            account.releaseShares(order.getSymbol(), remaining);
        }

        order.cancel();
        liveOrders.remove(orderId);
        return order;
    }

    /** 当前还挂在订单簿里的订单（只读），用于界面显示「未完成委托」 */
    public List<Order> getLiveOrders() {
        return List.copyOf(liveOrders.values());
    }

    /** 本次运行提交过的全部订单（只读），收盘时用来生成 orders.csv */
    public List<Order> getAllOrders() {
        return Collections.unmodifiableList(allOrders);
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

    /**
     * 冻结：买单冻结「限价 x 数量」的现金，卖单冻结全部股数。
     *
     * <p>买单按<b>限价</b>冻结是保守做法——实际成交价只会更低（被动方定价），
     * 多冻的部分在成交时退回，所以不会占用户便宜，只是确保绝不透支。
     */
    private void reserve(Account account, Order order) {
        if (order.getSide() == Side.BUY) {
            account.reserveCash(order.getPrice().multiply(BigDecimal.valueOf(order.getQuantity())));
        } else {
            account.reserveShares(order.getSymbol(), order.getQuantity());
        }
    }

    /**
     * 资金与持仓的划转：买方付钱拿股票，卖方给股票收钱。
     *
     * <p>和「直接改余额」的旧写法比，这里所有动作都走冻结：
     * <ol>
     *   <li>买方从冻结里扣掉预留额度，多冻的差价退回可用；</li>
     *   <li>卖方的股票从冻结里交割出去；</li>
     *   <li>收到的货款进卖方可用现金，买到的股票进买方可用持仓。</li>
     * </ol>
     *
     * @param buyerReservedUnitPrice 买方当初挂单时的限价（用来算这笔成交预留了多少钱）
     */
    private void settle(Account buyer, Account seller, String symbol,
                        BigDecimal dealPrice, int quantity, BigDecimal buyerReservedUnitPrice) {
        BigDecimal actualAmount = dealPrice.multiply(BigDecimal.valueOf(quantity));
        BigDecimal reservedAmount = buyerReservedUnitPrice.multiply(BigDecimal.valueOf(quantity));

        buyer.payFromFrozen(reservedAmount, actualAmount);
        seller.deliverFromFrozen(symbol, quantity);

        seller.deposit(actualAmount);
        buyer.addPosition(symbol, quantity);
    }
}
