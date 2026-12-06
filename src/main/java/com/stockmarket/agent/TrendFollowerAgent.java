package com.stockmarket.agent;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Side;

import java.math.BigDecimal;

/**
 * 趋势跟随：短均线在长均线上面就追多，跌破就跑。
 *
 * <p>这是最朴素的一种动量策略，用两条均线代替「看图」：
 * <ul>
 *   <li>最近 3 笔的均价 &gt; 最近 10 笔的均价（说明价格在往上走）→ 买；</li>
 *   <li>反过来（在往下走）→ 卖。</li>
 * </ul>
 *
 * <p>加了一个千分之 0.8 的死区，是为了别在横盘的时候被来回打脸——
 * 差得太少就当没看见。
 */
public class TrendFollowerAgent extends AbstractRuleAgent {

    private static final int FAST = 3;
    private static final int SLOW = 10;
    private static final BigDecimal UP = new BigDecimal("1.0003");
    private static final BigDecimal DOWN = new BigDecimal("0.9997");
    private static final int LOT = 50;

    public TrendFollowerAgent(String id, MatchingEngine engine, String symbol) {
        super(id, engine, symbol);
    }

    @Override
    public String strategyName() {
        return "趋势跟随";
    }

    @Override
    protected AgentDecision doDecide() {
        if (historySize() < SLOW) {
            note("行情不足，观望");
            return null;
        }

        BigDecimal fast = average(FAST);
        BigDecimal slow = average(SLOW);
        BigDecimal last = lastPrice();
        BookSnapshot book = engine.snapshot(getSymbol(), 1);

        if (fast.compareTo(slow.multiply(UP)) > 0) {
            // 追多：直接报卖一价，保证当场成交；没有卖单就往上让一点
            BigDecimal price = book.bestAsk() != null
                    ? book.bestAsk()
                    : tick(last.multiply(new BigDecimal("1.002")));
            if (!canAfford(price, LOT)) {
                note("现金不够，放弃追多");
                return null;
            }
            return new AgentDecision(Side.BUY, price, LOT,
                    "站上长线，追多 " + Money.fmt(price));
        }

        if (fast.compareTo(slow.multiply(DOWN)) < 0) {
            if (position() < LOT) {
                note("无底仓，无法止损");
                return null;
            }
            BigDecimal price = book.bestBid() != null
                    ? book.bestBid()
                    : tick(last.multiply(new BigDecimal("0.998")));
            return new AgentDecision(Side.SELL, price, LOT,
                    "跌破长线，止损 " + Money.fmt(price));
        }

        // 止盈：价格已经比长均线高出 1%，不管趋势还在不在，先落袋一部分。
        // 没有这条，趋势策略只会一路买到底，资金全冻在买单里，市场就不动了。
        if (position() >= LOT && last.compareTo(slow.multiply(new BigDecimal("1.01"))) > 0) {
            BigDecimal price = book.bestBid() != null
                    ? book.bestBid()
                    : tick(last.multiply(new BigDecimal("0.998")));
            return new AgentDecision(Side.SELL, price, LOT,
                    "高出长线 1%，止盈 " + Money.fmt(price));
        }

        note("均线粘合，观望");
        return null;
    }
}
