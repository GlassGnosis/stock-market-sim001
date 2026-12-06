package com.stockmarket.agent;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Side;

import java.math.BigDecimal;

/**
 * 均值回归：跌得比均价多就买，涨得比均价多就卖。
 *
 * <p>和趋势跟随正好相反——它赌的是「价格会回到平均水平」。
 * 两个策略放在同一个市场里，观点天然对立，成交才活跃得起来。
 */
public class MeanReversionAgent extends AbstractRuleAgent {

    private static final int WINDOW = 12;
    private static final BigDecimal CHEAP = new BigDecimal("0.9992");
    private static final BigDecimal RICH = new BigDecimal("1.0008");
    private static final int LOT = 50;

    public MeanReversionAgent(String id, MatchingEngine engine, String symbol) {
        super(id, engine, symbol);
    }

    @Override
    public String strategyName() {
        return "均值回归";
    }

    @Override
    protected AgentDecision doDecide() {
        if (historySize() < 8) {
            note("样本不足，观望");
            return null;
        }

        BigDecimal mean = average(WINDOW);
        BigDecimal last = lastPrice();
        BookSnapshot book = engine.snapshot(getSymbol(), 1);

        if (last.compareTo(mean.multiply(CHEAP)) < 0) {
            BigDecimal price = book.bestAsk() != null
                    ? book.bestAsk()
                    : tick(last.multiply(new BigDecimal("1.002")));
            if (!canAfford(price, LOT)) {
                note("价格偏低想接，但现金不够");
                return null;
            }
            return new AgentDecision(Side.BUY, price, LOT,
                    "低于均价，买入 " + Money.fmt(price));
        }

        if (last.compareTo(mean.multiply(RICH)) > 0) {
            if (position() < LOT) {
                note("价格偏高想卖，但手上没有 " + LOT + " 股");
                return null;
            }
            BigDecimal price = book.bestBid() != null
                    ? book.bestBid()
                    : tick(last.multiply(new BigDecimal("0.998")));
            return new AgentDecision(Side.SELL, price, LOT,
                    "高于均价，卖出 " + Money.fmt(price));
        }

        note("偏离不足，观望");
        return null;
    }
}
