package com.stockmarket.agent;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.MarketDataPublisher;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 规则型智能体的公共部分：记行情、算均价、算报价、报账户。
 *
 * <p>三个具体策略（趋势、均值回归、做市）共用这些能力，
 * 各自只需要实现 {@link #doDecide()} 一个方法——「看到这些之后我怎么办」。
 */
public abstract class AbstractRuleAgent implements TradingAgent {

    protected final String id;
    protected final MatchingEngine engine;
    protected final String symbol;

    /** 最近若干笔成交价，队尾是最新的 */
    private final List<BigDecimal> priceHistory = new ArrayList<>();

    private final AtomicInteger decisions = new AtomicInteger();
    private volatile String lastThought = "刚进场，还在观察";

    protected AbstractRuleAgent(String id, MatchingEngine engine, String symbol) {
        this.id = id;
        this.engine = engine;
        this.symbol = symbol;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String symbol() {
        return symbol;
    }

    @Override
    public String lastThought() {
        return lastThought;
    }

    @Override
    public int decisionCount() {
        return decisions.get();
    }

    /** 眼睛：只收自己这只股票的行情 */
    @Override
    public void onMarketData(MarketDataPublisher.MarketDataEvent event) {
        if (!symbol.equals(event.symbol())) {
            return;
        }
        synchronized (priceHistory) {
            priceHistory.add(event.lastPrice());
            while (priceHistory.size() > historyLimit()) {
                priceHistory.remove(0);
            }
        }
    }

    /** 脑子：把「记一笔想法」这件琐事收在这里，子类只关心算 */
    @Override
    public AgentDecision decide() {
        AgentDecision decision = doDecide();
        decisions.incrementAndGet();
        if (decision != null) {
            lastThought = decision.reason();
        }
        return decision;
    }

    /** 子类在「这轮不动手」时写一句为什么，界面才不会只显示「不动手」 */
    protected void note(String thought) {
        lastThought = thought;
    }

    /** 子类实现：给定手上的行情和账户，这一轮做什么 */
    protected abstract AgentDecision doDecide();

    /** 保留多少笔历史价格 */
    protected int historyLimit() {
        return 20;
    }

    // ------------------------------------------------------------------
    // 给子类用的工具
    // ------------------------------------------------------------------

    /** 历史价格副本（按时间从早到晚） */
    protected List<BigDecimal> history() {
        synchronized (priceHistory) {
            return new ArrayList<>(priceHistory);
        }
    }

    protected int historySize() {
        synchronized (priceHistory) {
            return priceHistory.size();
        }
    }

    /** 最新一笔成交价；没有行情返回 null */
    protected BigDecimal lastPrice() {
        List<BigDecimal> h = history();
        return h.isEmpty() ? null : h.get(h.size() - 1);
    }

    /** 最近 n 笔的均价；数量不足返回 null */
    protected BigDecimal average(int n) {
        List<BigDecimal> h = history();
        if (h.isEmpty()) {
            return null;
        }
        int from = Math.max(0, h.size() - n);
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = from; i < h.size(); i++) {
            sum = sum.add(h.get(i));
        }
        return sum.divide(BigDecimal.valueOf(h.size() - from), 4, RoundingMode.HALF_UP);
    }

    /** 统一把价格收成两位小数，股票报价没有三位 */
    protected static BigDecimal tick(BigDecimal price) {
        return price.setScale(2, RoundingMode.HALF_UP);
    }

    /** 自己的账户 */
    protected Account account() {
        return engine.getAccount(id);
    }

    /** 自己还挂着的委托（撤单、判断资金占用时用） */
    protected List<Order> myLiveOrders() {
        List<Order> mine = new ArrayList<>();
        for (Order order : engine.getLiveOrders()) {
            if (id.equals(order.getOwnerId())) {
                mine.add(order);
            }
        }
        return mine;
    }

    /** 手上可用股数 */
    protected int position() {
        Account acc = account();
        return acc == null ? 0 : acc.getPosition(symbol);
    }

    /** 可用现金够不够买这么多 */
    protected boolean canAfford(BigDecimal price, int quantity) {
        Account acc = account();
        if (acc == null) {
            return false;
        }
        BigDecimal need = price.multiply(BigDecimal.valueOf(quantity));
        return acc.getCash().compareTo(need) >= 0;
    }

    protected String getSymbol() {
        return symbol;
    }
}
