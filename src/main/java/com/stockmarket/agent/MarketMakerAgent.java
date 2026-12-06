package com.stockmarket.agent;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Side;

import java.math.BigDecimal;

/**
 * 做市商：库存低了就接货，库存高了就出货，靠来回倒手赚差价。
 *
 * <p>真实市场里的做市商同时报买价和卖价，赚的是买卖价差。
 * 这里做了一个简化版：<b>只按库存方向报一边</b>。
 * <ul>
 *   <li>持仓不到 100 股 → 报买价补库存；</li>
 *   <li>持仓超过 100 股 → 报卖价减库存。</li>
 * </ul>
 *
 * <p>它在整个系统里的作用很关键：另外两个策略都靠「等对手方」，
 * 如果没人挂单，它们想买买不到、想卖卖不掉。做市商一直在双边报价，
 * 市场才有流动性，多智能体才跑得动。
 */
public class MarketMakerAgent extends AbstractRuleAgent {

    private static final int TARGET_POSITION = 150;
    private static final int LOT = 50;

    public MarketMakerAgent(String id, MatchingEngine engine, String symbol) {
        super(id, engine, symbol);
    }

    @Override
    public String strategyName() {
        return "做市商";
    }

    @Override
    protected AgentDecision doDecide() {
        BigDecimal last = lastPrice();
        if (last == null) {
            note("还没有成交价，先不报价");
            return null;
        }

        // 做市商只在报价明显偏离时才撤单改价。
        // 每轮都撤的话，挂单活不过一个来回，谁也别想吃到；
        // 而完全不撤，价格跑远了又赚不到价差。
        for (com.stockmarket.business.model.Order stale : myLiveOrders()) {
            BigDecimal gap = stale.getPrice().subtract(last).abs()
                    .divide(last, 6, java.math.RoundingMode.HALF_UP);
            if (gap.compareTo(new BigDecimal("0.005")) > 0) {
                try {
                    engine.cancelOrder(stale.getId());
                } catch (RuntimeException ignored) {
                    // 这单可能刚好在撤之前成交了
                }
            }
        }

        // 手上还有两张有效报价就别再加，否则钱全冻在挂单里
        if (myLiveOrders().size() >= 2) {
            note("报价有效，等成交");
            return null;
        }

        BookSnapshot book = engine.snapshot(getSymbol(), 1);
        int pos = position();

        if (pos < TARGET_POSITION) {
            // 库存不足：贴着卖一报，宁可当场成交也要把货补上
            BigDecimal price = book.bestAsk() != null
                    ? book.bestAsk()
                    : tick(last.multiply(new BigDecimal("1.001")));
            if (!canAfford(price, LOT)) {
                note("想补库存，但现金不够");
                return null;
            }
            return new AgentDecision(Side.BUY, price, LOT,
                    "库存 " + pos + "，补货 " + Money.fmt(price));
        }

        // 库存偏高：贴着买一报，把货出掉
        BigDecimal price = book.bestBid() != null
                ? book.bestBid()
                : tick(last.multiply(new BigDecimal("0.999")));
        return new AgentDecision(Side.SELL, price, LOT,
                "库存 " + pos + "，出货 " + Money.fmt(price));
    }
}
