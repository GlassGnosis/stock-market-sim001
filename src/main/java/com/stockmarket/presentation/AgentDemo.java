package com.stockmarket.presentation;

import com.stockmarket.agent.AgentRunner;
import com.stockmarket.agent.TradingAgent;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.DepthLevel;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Trade;
import com.stockmarket.data.Config;

import java.math.BigDecimal;
import java.util.List;

/**
 * 多智能体命令行演示：不开界面，看四个策略怎么把市场转起来。
 *
 * <p>和图形界面共用 {@link SimulationSetup} 搭出来的同一个市场，
 * 区别只是这边用 println 打、那边用表格画。
 *
 * <p>用法：{@code java -cp target/classes com.stockmarket.presentation.AgentDemo [秒数]}
 */
public final class AgentDemo {

    public static void main(String[] args) {
        ConsoleView.forceUtf8Console();
        int seconds = args.length > 0 ? parseInt(args[0], 30) : 30;
        new AgentDemo().run(seconds);
    }

    private void run(int seconds) {
        long interval = Math.max(1, Config.aiDecisionIntervalSeconds()) * 1000L;
        SimulationSetup setup = new SimulationSetup(interval);

        MatchingEngine engine = setup.engine;
        AgentRunner runner = setup.runner;
        List<TradingAgent> agents = setup.agents;
        String symbol = setup.mainSymbol;

        banner(engine, symbol, seconds, interval, agents);
        runner.start();

        long deadline = System.currentTimeMillis() + seconds * 1000L;
        int round = 1;
        while (System.currentTimeMillis() < deadline) {
            sleep(Math.min(5000, Math.max(500, deadline - System.currentTimeMillis())));
            System.out.println("---------- 第 " + round + " 次观察 ----------");
            printBook(engine.snapshot(symbol, 3));
            printAgents(runner);
            round++;
            System.out.println();
        }

        runner.stop();

        System.out.println("========== 收盘 ==========");
        printBook(engine.snapshot(symbol, 5));
        printResult(engine, agents, symbol);
        setup.shutdown();
    }

    // ------------------------------------------------------------------

    private void banner(MatchingEngine engine, String symbol, int seconds,
                        long interval, List<TradingAgent> agents) {
        System.out.println("==========================================================");
        System.out.println("  多智能体演示：" + agents.size() + " 个策略同时跑 " + seconds + " 秒");
        System.out.println("  股票池 " + String.join(" / ", engine.getSymbols()) + "，主看 " + symbol);
        System.out.println("  每个智能体每 " + (interval / 1000) + " 秒决策一次，各自跑在独立线程里");
        System.out.println("==========================================================");
        System.out.println();
    }

    private void printBook(BookSnapshot book) {
        System.out.println("  " + book.symbol() + " 盘口   最新价 "
                + (book.lastPrice() == null ? "—" : Money.fmt(book.lastPrice()))
                + "   价差 " + (book.spread() == null ? "—" : Money.fmt(book.spread())));
        for (int i = book.asks().size() - 1; i >= 0; i--) {
            DepthLevel level = book.asks().get(i);
            System.out.println("      卖" + (i + 1) + "  " + Money.fmt(level.price())
                    + "  " + level.quantity() + " 股");
        }
        for (int i = 0; i < book.bids().size(); i++) {
            DepthLevel level = book.bids().get(i);
            System.out.println("      买" + (i + 1) + "  " + Money.fmt(level.price())
                    + "  " + level.quantity() + " 股");
        }
        if (book.asks().isEmpty() && book.bids().isEmpty()) {
            System.out.println("      （盘口空了）");
        }
    }

    private void printAgents(AgentRunner runner) {
        for (AgentRunner.AgentStatus status : runner.statuses()) {
            System.out.println("      " + pad(status.id(), 10)
                    + pad(status.strategy(), 12)
                    + "决策 " + status.decisions() + " 次   " + status.thought());
        }
    }

    private void printResult(MatchingEngine engine, List<TradingAgent> agents, String symbol) {
        BigDecimal last = engine.lastPrice(symbol);
        System.out.println("  成交笔数：" + engine.getTradeCount());
        System.out.println("  最新价：" + (last == null ? "—" : Money.fmt(last)));
        System.out.println();

        List<Trade> trades = engine.recentTrades(8);
        if (!trades.isEmpty()) {
            System.out.println("  最后几笔：");
            for (Trade trade : trades) {
                System.out.println("      " + trade.getSymbol() + "  "
                        + trade.getQuantity() + " 股 @ " + Money.fmt(trade.getPrice())
                        + "   " + trade.getBuyerId() + " ← " + trade.getSellerId());
            }
            System.out.println();
        }

        for (TradingAgent agent : agents) {
            Account account = engine.getAccount(agent.id());
            System.out.println("  " + pad(agent.id(), 10)
                    + "可用 " + pad(Money.fmt(account.getCash()), 12)
                    + "冻结 " + pad(Money.fmt(account.getFrozenCash()), 12)
                    + "持仓 " + account.positionsAsText());
        }

        System.out.println();
        System.out.println("  说明：每个智能体跑在独立线程里，下单都进撮合引擎的同一把锁，");
        System.out.println("        所以「想」是并行的，「成交」是排队的——这正是要验证的地方。");
    }

    private static String pad(String text, int width) {
        StringBuilder sb = new StringBuilder(text == null ? "" : text);
        while (sb.length() < width) {
            sb.append(' ');
        }
        return sb.toString();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
