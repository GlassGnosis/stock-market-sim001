package com.stockmarket.presentation;

import com.stockmarket.agent.AgentRunner;
import com.stockmarket.agent.MarketMakerAgent;
import com.stockmarket.agent.MeanReversionAgent;
import com.stockmarket.agent.NoiseTraderAgent;
import com.stockmarket.agent.TradingAgent;
import com.stockmarket.agent.TrendFollowerAgent;
import com.stockmarket.agent.llm.HttpLlmClient;
import com.stockmarket.agent.llm.LlmClient;
import com.stockmarket.agent.llm.LlmTradingAgent;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.MarketDataPublisher;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Side;
import com.stockmarket.data.Config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 搭建一个「开箱就能跑」的市场：账户、初始盘口、智能体，一次配齐。
 *
 * <p>图形界面和命令行演示都用这一份，好处是两边看到的数字是同一套。
 * 之前写演示脚本时踩过坑：一个入口改了下单量，另一个入口还按老数字讲，
 * 讲的时候对不上。
 */
public final class SimulationSetup {

    public static final String HUMAN_A = "人工经纪商-A";
    public static final String HUMAN_B = "人工经纪商-B";

    /** 主看股票：智能体都盯这一只 */
    public final String mainSymbol;

    public final MatchingEngine engine;
    public final AgentRunner runner;
    public final List<TradingAgent> agents = new ArrayList<>();

    public SimulationSetup(long agentIntervalMillis) {
        List<String> symbols = Config.stockSymbols();
        this.mainSymbol = symbols.get(0);
        this.engine = new MatchingEngine(symbols);

        buildAccounts(symbols);
        buildOpeningBook();
        buildAgents(agentIntervalMillis);

        this.runner = new AgentRunner(engine, agentIntervalMillis);
        agents.forEach(runner::add);
    }

    // ------------------------------------------------------------------

    /** 两个人工账户：各持一部分底仓，盘口才有卖单可挂 */
    private void buildAccounts(List<String> symbols) {
        Account a = new Account(HUMAN_A, Config.humanInitialBalance());
        a.addPosition(mainSymbol, 500);
        a.withdraw(Config.initialPrice(mainSymbol).multiply(BigDecimal.valueOf(500)));

        Account b = new Account(HUMAN_B, Config.humanInitialBalance());
        for (int i = 1; i < symbols.size(); i++) {
            String symbol = symbols.get(i);
            int qty = i == 1 ? 100 : 150;
            b.addPosition(symbol, qty);
            b.withdraw(Config.initialPrice(symbol).multiply(BigDecimal.valueOf(qty)));
        }

        engine.registerAccount(a);
        engine.registerAccount(b);
    }

    /**
     * 开盘挂单：给每只股票铺一点深度。
     *
     * <p>不铺也可以，但一打开界面三只股票全是空的，
     * 用户第一眼会以为程序坏了。
     */
    private void buildOpeningBook() {
        // 主股票：卖三档、买三档，盘口看着才像真的
        engine.submitOrder(HUMAN_A, mainSymbol, Side.SELL, new BigDecimal("175.80"), 200);
        engine.submitOrder(HUMAN_A, mainSymbol, Side.SELL, new BigDecimal("175.60"), 200);
        engine.submitOrder(HUMAN_A, mainSymbol, Side.SELL, new BigDecimal("175.40"), 100);

        engine.submitOrder(HUMAN_B, mainSymbol, Side.BUY, new BigDecimal("175.20"), 100);
        engine.submitOrder(HUMAN_B, mainSymbol, Side.BUY, new BigDecimal("175.00"), 100);
        engine.submitOrder(HUMAN_B, mainSymbol, Side.BUY, new BigDecimal("174.80"), 80);

        // 另外两只：挂成多档卖单。一来展示「每只股票一本独立订单簿」，
        // 二来让「一张买单连吃几档」在界面上真的看得见：
        // B 手上 GOOGL 100 股、TSLA 150 股，按每档 50 股拆开，档与档差 0.4%。
        // 如果只挂一档 100 股，A 无论买多少都只成交一笔，回执上就看不出分层。
        List<String> symbols = new ArrayList<>(engine.getSymbols());
        for (int i = 1; i < symbols.size(); i++) {
            String symbol = symbols.get(i);
            int holding = i == 1 ? 100 : 150;
            BigDecimal open = Config.initialPrice(symbol);
            int levels = holding / 50;
            for (int level = 0; level < levels; level++) {
                BigDecimal ask = open
                        .multiply(BigDecimal.valueOf(1.005 + 0.004 * level))
                        .setScale(2, RoundingMode.HALF_UP);
                engine.submitOrder(HUMAN_B, symbol, Side.SELL, ask, 50);
            }
        }
    }

    private void buildAgents(long agentIntervalMillis) {
        agents.add(new TrendFollowerAgent("AI-趋势", engine, mainSymbol));
        agents.add(new MeanReversionAgent("AI-均值", engine, mainSymbol));
        agents.add(new MarketMakerAgent("AI-做市", engine, mainSymbol));
        agents.add(new NoiseTraderAgent("AI-噪声", engine, mainSymbol, 20261112L));

        // 配了 key 才多出一个大模型交易员；没配就四个人照常跑
        if (Config.llmReady()) {
            LlmClient client = new HttpLlmClient(Config.llmEndpoint(), Config.llmApiKey(),
                    Config.llmModel());
            agents.add(new LlmTradingAgent("AI-大模型", engine, mainSymbol, client));
        }

        MarketDataPublisher marketData = engine.marketData();
        for (int i = 0; i < agents.size(); i++) {
            TradingAgent agent = agents.get(i);
            Account account = new Account(agent.id(), Config.aiInitialBalance());
            // 均值策略和做市商要有底仓，否则开盘只能买、不能卖
            int seed = i == 1 ? 100 : (i == 2 ? 300 : 0);
            if (seed > 0) {
                BigDecimal cost = Config.initialPrice(mainSymbol).multiply(BigDecimal.valueOf(seed));
                account.addPosition(mainSymbol, seed);
                account.withdraw(cost);
            }
            engine.registerAccount(account);
            marketData.subscribe(agent);
        }

        seedHistory(marketData, mainSymbol, Config.initialPrice(mainSymbol));
    }

    /**
     * 开盘前塞一组历史价。
     *
     * <p>均线策略至少要 10 笔行情才算得出均线，而行情只在成交时产生。
     * 刚开盘一笔都没成交，所有智能体都会「样本不足」干等着。
     */
    private void seedHistory(MarketDataPublisher marketData, String symbol, BigDecimal open) {
        BigDecimal[] wave = {
                new BigDecimal("0.9980"), new BigDecimal("0.9988"),
                new BigDecimal("0.9995"), new BigDecimal("1.0002"),
                new BigDecimal("1.0008"), new BigDecimal("1.0003"),
                new BigDecimal("0.9997"), new BigDecimal("1.0005"),
                new BigDecimal("1.0012"), new BigDecimal("1.0009")
        };
        for (int i = 0; i < wave.length; i++) {
            BigDecimal price = open.multiply(wave[i]).setScale(2, RoundingMode.HALF_UP);
            marketData.publish(new MarketDataPublisher.MarketDataEvent(symbol, price, -(i + 1L), 0));
        }
    }

    /** 停止所有智能体线程 */
    public void shutdown() {
        runner.stop();
    }
}
