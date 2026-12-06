package com.stockmarket.agent;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Side;

import java.math.BigDecimal;
import java.util.Random;

/**
 * 噪声交易者：不分析、不预测，随手买随手卖。
 *
 * <p>它存在的理由很实在——另外三个策略都是「看到信号才动」，
 * 而信号来自价格变化，价格变化又来自成交。
 * 如果谁都不先动手，市场就僵在那儿，一笔也成交不了。
 * 真实市场里也有大量这样的参与者（散户随手单），学术上叫噪声交易者。
 *
 * <p>加上它之后，订单流就有了，价格开始波动，
 * 趋势和均值策略才有东西可判断。
 */
public class NoiseTraderAgent extends AbstractRuleAgent {

    private static final int LOT = 50;

    /** 每轮有这么大概率「什么也不做」，避免交易过于机械 */
    private static final double IDLE_CHANCE = 0.3;

    private final Random random;

    public NoiseTraderAgent(String id, MatchingEngine engine, String symbol, long seed) {
        super(id, engine, symbol);
        this.random = new Random(seed);
    }

    @Override
    public String strategyName() {
        return "随机交易";
    }

    @Override
    protected AgentDecision doDecide() {
        BigDecimal last = lastPrice();
        if (last == null) {
            note("还没开盘价，等着");
            return null;
        }

        if (random.nextDouble() < IDLE_CHANCE) {
            note("这轮没想法");
            return null;
        }

        BookSnapshot book = engine.snapshot(getSymbol(), 1);
        boolean wantBuy = random.nextBoolean();

        if (wantBuy) {
            BigDecimal price = book.bestAsk() != null
                    ? book.bestAsk()
                    : tick(last.multiply(new BigDecimal("1.002")));
            if (!canAfford(price, LOT)) {
                note("想买，钱不够了");
                return null;
            }
            return new AgentDecision(Side.BUY, price, LOT, "随手买一点");
        }

        if (position() < LOT) {
            note("想卖，手上没货");
            return null;
        }
        BigDecimal price = book.bestBid() != null
                ? book.bestBid()
                : tick(last.multiply(new BigDecimal("0.998")));
        return new AgentDecision(Side.SELL, price, LOT, "随手卖一点");
    }
}
