package com.stockmarket.agent;

import com.stockmarket.agent.llm.HttpLlmClient;
import com.stockmarket.agent.llm.LlmTradingAgent;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.MarketDataPublisher;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Side;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 智能体与 LLM 接入的测试。
 *
 * <p>重点测两件容易出事的地方：
 * 一个是模型回复的解析（写错一个正则，模型说 HOLD 也可能被当成下单）；
 * 一个是 JSON 取值（转义没处理，中文回复就会缺字）。
 */
class AgentDecisionTest {

    private static final String SYMBOL = "AAPL";

    private MatchingEngine engine;

    @BeforeEach
    void setUp() {
        engine = new MatchingEngine(List.of(SYMBOL));
        Account alice = new Account("alice", new BigDecimal("100000.00"));
        Account bob = new Account("bob", new BigDecimal("100000.00"));
        alice.addPosition(SYMBOL, 1000);
        bob.addPosition(SYMBOL, 1000);
        engine.registerAccount(alice);
        engine.registerAccount(bob);
    }

    // ------------------------------------------------------------------
    // 模型回复解析
    // ------------------------------------------------------------------

    @Test
    @DisplayName("模型回「BUY 价格 数量」能解析成买入")
    void parseBuy() {
        AgentDecision decision = LlmTradingAgent.parse("BUY 175.50 100");
        assertNotNull(decision);
        assertEquals(Side.BUY, decision.side());
        assertEquals(0, new BigDecimal("175.50").compareTo(decision.price()));
        assertEquals(100, decision.quantity());
    }

    @Test
    @DisplayName("模型回「SELL 价格 数量」能解析成卖出")
    void parseSell() {
        AgentDecision decision = LlmTradingAgent.parse("SELL 176.20 50");
        assertNotNull(decision);
        assertEquals(Side.SELL, decision.side());
        assertEquals(50, decision.quantity());
    }

    @Test
    @DisplayName("中文的「买入 价格 数量」也认")
    void parseChinese() {
        AgentDecision decision = LlmTradingAgent.parse("买入 175.50 100");
        assertNotNull(decision);
        assertEquals(Side.BUY, decision.side());
    }

    @Test
    @DisplayName("HOLD 表示不动，不能变成订单")
    void parseHold() {
        assertNull(LlmTradingAgent.parse("HOLD"));
        assertNull(LlmTradingAgent.parse("不买不卖，先看看。"));
        assertNull(LlmTradingAgent.parse(""));
        assertNull(LlmTradingAgent.parse(null));
    }

    @Test
    @DisplayName("数量超过上限或价格非正的回复一律丢弃")
    void parseRejectsUnsafeValues() {
        assertNull(LlmTradingAgent.parse("BUY 175.50 99999"));
        assertNull(LlmTradingAgent.parse("BUY 0 100"));
        assertNull(LlmTradingAgent.parse("BUY 175.50 0"));
    }

    @Test
    @DisplayName("解析时能容忍前后多余的话")
    void parseToleratesNoise() {
        AgentDecision decision = LlmTradingAgent.parse(
                "我觉得可以试一下：BUY 175.50 100，注意风险。");
        assertNotNull(decision);
        assertEquals(Side.BUY, decision.side());
    }

    // ------------------------------------------------------------------
    // JSON 取值
    // ------------------------------------------------------------------

    @Test
    @DisplayName("能从 OpenAI 格式的回复里取出 content")
    void extractContent() {
        String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\","
                + "\"content\":\"BUY 175.50 100\"}}]}";
        assertEquals("BUY 175.50 100", HttpLlmClient.extractContent(json));
    }

    @Test
    @DisplayName("content 里的转义引号和换行要还原")
    void extractEscapedContent() {
        String json = "{\"content\":\"他说：\\\"买入\\\"\\n然后等着\"}";
        assertEquals("他说：\"买入\"\n然后等着", HttpLlmClient.extractContent(json));
    }

    @Test
    @DisplayName("回复里没有 content 字段时抛异常，而不是返回空串")
    void extractMissingContent() {
        assertThrows(IllegalStateException.class,
                () -> HttpLlmClient.extractContent("{\"error\":\"invalid key\"}"));
    }

    // ------------------------------------------------------------------
    // 策略决策
    // ------------------------------------------------------------------

    @Test
    @DisplayName("做市商库存低于目标时补货，高于目标时出货")
    void marketMakerFollowsInventory() {
        MarketDataPublisher marketData = engine.marketData();
        MarketDataPublisher.MarketDataEvent event = new MarketDataPublisher.MarketDataEvent(
                SYMBOL, new BigDecimal("100.00"), 1L, 10);
        marketData.publish(event);

        // alice 在 setUp 里已经有 1000 股，远超目标库存 → 应该出货
        MarketMakerAgent holder = new MarketMakerAgent("alice", engine, SYMBOL);
        holder.onMarketData(event);
        AgentDecision sell = holder.decide();
        assertNotNull(sell);
        assertEquals(Side.SELL, sell.side());

        // carol 一股都没有 → 应该补货
        engine.registerAccount(new Account("carol", new BigDecimal("100000.00")));
        MarketMakerAgent empty = new MarketMakerAgent("carol", engine, SYMBOL);
        empty.onMarketData(event);
        AgentDecision buy = empty.decide();
        assertNotNull(buy);
        assertEquals(Side.BUY, buy.side());
    }

    @Test
    @DisplayName("没有行情时所有策略都不动手")
    void noMarketDataMeansNoDecision() {
        TrendFollowerAgent trend = new TrendFollowerAgent("bob", engine, SYMBOL);
        MeanReversionAgent mean = new MeanReversionAgent("bob", engine, SYMBOL);
        MarketMakerAgent maker = new MarketMakerAgent("bob", engine, SYMBOL);

        assertNull(trend.decide());
        assertNull(mean.decide());
        assertNull(maker.decide());
    }

    // ------------------------------------------------------------------
    // 调度器
    // ------------------------------------------------------------------

    @Test
    @DisplayName("调度器执行决策后下单成功，并留下一条成功日志")
    void runnerExecutesDecision() {
        engine.submitOrder("alice", SYMBOL, Side.SELL, new BigDecimal("100.00"), 100);

        AgentRunner runner = new AgentRunner(engine, 1000);
        TradingAgent buyer = new FixedAgent("bob",
                new AgentDecision(Side.BUY, new BigDecimal("100.00"), 100, "测试买入"));

        AgentRunner.LogEntry entry = runner.actOnce(buyer);

        assertNotNull(entry);
        assertTrue(entry.success());
        assertEquals(1, engine.getTradeCount());
    }

    @Test
    @DisplayName("资金不够时下单被拒，日志标记为失败而不是抛给上层")
    void runnerCapturesRejection() {
        AgentRunner runner = new AgentRunner(engine, 1000);
        TradingAgent poor = new FixedAgent("bob",
                new AgentDecision(Side.BUY, new BigDecimal("999.00"), 1000, "买很多"));

        AgentRunner.LogEntry entry = runner.actOnce(poor);

        assertNotNull(entry);
        assertTrue(!entry.success());
        assertTrue(entry.text().contains("被拒"));
    }

    /** 测试用的固定决策智能体：不依赖行情和历史 */
    private record FixedAgent(String id, AgentDecision decision) implements TradingAgent {

        @Override
        public String symbol() {
            return SYMBOL;
        }

        @Override
        public String strategyName() {
            return "测试";
        }

        @Override
        public AgentDecision decide() {
            return decision;
        }

        @Override
        public String lastThought() {
            return decision.reason();
        }

        @Override
        public int decisionCount() {
            return 1;
        }

        @Override
        public void onMarketData(MarketDataPublisher.MarketDataEvent event) {
            // 测试里不需要行情
        }
    }
}
