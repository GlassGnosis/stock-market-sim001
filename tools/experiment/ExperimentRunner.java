package experiment;

import com.stockmarket.agent.TradingAgent;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.MarketDataPublisher;
import com.stockmarket.business.PerformanceTracker;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Trade;
import com.stockmarket.data.Config;
import com.stockmarket.presentation.ConsoleView;
import com.stockmarket.presentation.SimulationSetup;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 实验装置：把 {@link SimulationSetup} 搭出来的市场跑一段时间，把绩效指标导出成 CSV。
 *
 * <p><b>为什么不放在 src/main/java 里？</b>
 * 它不是系统的一部分，是「拿来测系统」的仪器。放在 tools 下单独编译，
 * 交付的系统本体一个类都没多，JavaDoc、类图、设计文档都不用跟着改。
 *
 * <p><b>指标从哪来？</b>
 * 收益率、胜率、最大回撤直接复用业务层的 {@link PerformanceTracker}——
 * 也就是系统里那个组件，而不是实验脚本另写一套算法。
 * 引擎没有「成交回调」接口，所以这里起一个采样线程每隔 100 毫秒把新增的成交
 * 喂给追踪器，并顺手做一次权益快照。
 *
 * <p><b>用法：</b>
 * <pre>
 *   javac -cp target/classes -d target/experiment tools/experiment/ExperimentRunner.java
 *   java -cp "target/classes;target/experiment" experiment.ExperimentRunner ^
 *        target/experiment 90 1 1000 main
 * </pre>
 * 参数依次是：输出目录、时长（秒）、重复次数、决策间隔（毫秒）、批次名。
 */
public final class ExperimentRunner {

    /** 采样间隔：100 毫秒。越密，最大回撤算得越接近真实 */
    private static final long SAMPLE_MS = 100L;

    /** 权益曲线每多少毫秒记一个点（1 秒一个点，避免 CSV 太胖） */
    private static final long CURVE_MS = 1000L;

    private ExperimentRunner() {
    }

    public static void main(String[] args) throws Exception {
        ConsoleView.forceUtf8Console();

        Path out = Paths.get(args.length > 0 ? args[0] : "target/experiment");
        int durationSec = args.length > 1 ? Integer.parseInt(args[1]) : 90;
        int repeat = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        long intervalMs = args.length > 3 ? Long.parseLong(args[3]) : 1000L;
        String tag = args.length > 4 ? args[4] : "main";

        Files.createDirectories(out);

        List<String> rows = new ArrayList<>();
        List<String> curves = new ArrayList<>();
        rows.add("run,durationSec,intervalMs,owner,strategy,initialEquity,finalEquity,"
                + "returnPct,maxDrawdownPct,winRatePct,closedTrades,buyTrades,sellTrades,"
                + "orders,decisions,finalPosition,finalCash,openPrice,lastPrice,marketTrades");
        curves.add("run,second,owner,equity");

        for (int i = 1; i <= repeat; i++) {
            String runId = repeat == 1 ? tag : tag + "-" + i;
            runOnce(runId, durationSec, intervalMs, rows, curves, out);
        }

        write(out.resolve(tag + "-runs.csv"), rows);
        write(out.resolve(tag + "-equity.csv"), curves);
        System.out.println();
        System.out.println("=== " + tag + " 完成，" + repeat + " 轮，输出在 " + out.toAbsolutePath());
    }

    // ------------------------------------------------------------------
    // 一轮实验
    // ------------------------------------------------------------------

    private static void runOnce(String runId, int durationSec, long intervalMs,
                                List<String> rows, List<String> curves, Path out) throws Exception {
        SimulationSetup setup = new SimulationSetup(intervalMs);
        MatchingEngine engine = setup.engine;
        String symbol = setup.mainSymbol;
        PerformanceTracker tracker = new PerformanceTracker();

        // 系统只在主股票上播种历史行情，另外两只股票在首次成交前压根没有「最新价」，
        // 而 Account.totalEquity 遇到没有价格的持仓会直接跳过——等于按 0 估值。
        // 结果就是人工经纪商-B（持有 GOOGL/TSLA）一开盘就显示 -51%。
        // 实验里给每只股票补一条「昨收价」，让所有账户用同一个估值口径。
        int seedSeq = 1;
        for (String s : engine.getSymbols()) {
            if (engine.lastPrice(s) == null) {
                engine.marketData().publish(new MarketDataPublisher.MarketDataEvent(
                        s, Config.initialPrice(s), -(100L + seedSeq++), 0));
            }
        }

        // 开盘底仓没有成交记录，成本要手工补登记，否则卖出时胜率永远算不出来。
        // 建仓价就是 config.properties 里的初始价（SimulationSetup 正是按它扣的钱）。
        for (Account account : engine.accountManager().all()) {
            for (String s : engine.getSymbols()) {
                int held = account.getTotalPosition(s);
                if (held > 0) {
                    tracker.registerOpeningPosition(account.getOwnerId(), s, held, Config.initialPrice(s));
                }
            }
        }

        System.out.println();
        System.out.println("---------- " + runId + "  时长 " + durationSec + "s  间隔 "
                + intervalMs + "ms ----------");

        final Object lock = new Object();
        final boolean[] stopSignal = new boolean[]{false};
        final int[] tradeIndex = new int[]{0};
        final long startNanos = System.nanoTime();

        Thread sampler = new Thread(() -> sampleLoop(engine, tracker, lock, stopSignal,
                tradeIndex, curves, runId, startNanos), "sampler");
        sampler.setDaemon(true);
        sampler.start();

        setup.runner.start();
        Thread.sleep(durationSec * 1000L);
        setup.runner.stop();

        synchronized (lock) {
            stopSignal[0] = true;
        }
        sampler.join(2000);

        // 收尾：把最后一批成交和最后一次快照补齐
        synchronized (lock) {
            drainTrades(engine, tracker, tradeIndex);
            synchronized (engine) {
                tracker.snapshot(engine.accountManager().all(), engine.lastPrices());
            }
        }

        Map<String, BigDecimal> lastPrices = engine.lastPrices();
        report(runId, durationSec, intervalMs, setup, tracker, lastPrices, rows, out);

        setup.shutdown();
    }

    /** 采样线程：喂成交、做快照、记曲线 */
    private static void sampleLoop(MatchingEngine engine, PerformanceTracker tracker,
                                   Object lock, boolean[] stopSignal, int[] tradeIndex,
                                   List<String> curves, String runId, long startNanos) {
        long nextCurveAt = CURVE_MS;   // 单位：毫秒，和 elapsedMs 对齐
        while (true) {
            synchronized (lock) {
                if (stopSignal[0]) {
                    return;
                }
            }
            try {
                long now = System.nanoTime();
                synchronized (lock) {
                    drainTrades(engine, tracker, tradeIndex);
                    // 快照必须和撮合持同一把锁：一笔成交里「买方扣现金」和「买方加持仓」
                    // 是两步，中间被采样到就会算出几秒钟的假回撤（实测出现过 8.79%，
                    // 而账户真实波动不到 0.4%）。
                    synchronized (engine) {
                        Map<String, BigDecimal> prices = engine.lastPrices();
                        tracker.snapshot(engine.accountManager().all(), prices);

                        long elapsedMs0 = (now - startNanos) / 1_000_000L;
                        if (elapsedMs0 >= nextCurveAt) {
                            nextCurveAt += CURVE_MS;
                            String sec0 = String.format(Locale.ROOT, "%.1f", elapsedMs0 / 1000.0);
                            for (Account account : engine.accountManager().all()) {
                                curves.add(runId + "," + sec0 + "," + account.getOwnerId() + ","
                                        + account.totalEquity(prices).toPlainString());
                            }
                        }
                    }

                }
                Thread.sleep(SAMPLE_MS);
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                // 采样期偶发的数据竞争不该打断实验，跳过这一拍继续
            }
        }
    }

    /** 把 tradeIndex 之后的新成交喂给追踪器（引擎的列表不是线程安全的，读要拿同一把锁） */
    private static void drainTrades(MatchingEngine engine, PerformanceTracker tracker, int[] tradeIndex) {
        List<Trade> all;
        synchronized (engine) {
            all = engine.getTradeLog();
            if (all.size() <= tradeIndex[0]) {
                return;
            }
            List<Trade> fresh = new ArrayList<>(all.subList(tradeIndex[0], all.size()));
            tradeIndex[0] = all.size();
            for (Trade trade : fresh) {
                tracker.onTrade(trade);
            }
        }
    }

    // ------------------------------------------------------------------
    // 结算与导出
    // ------------------------------------------------------------------

    private static void report(String runId, int durationSec, long intervalMs, SimulationSetup setup,
                               PerformanceTracker tracker, Map<String, BigDecimal> lastPrices,
                               List<String> rows, Path out) throws IOException {
        MatchingEngine engine = setup.engine;
        String symbol = setup.mainSymbol;
        Collection<Account> accounts = engine.accountManager().all();
        // 开盘参考价与收盘价：用来把「策略赚的钱」和「市场整体涨跌」分开看
        BigDecimal openPrice = Config.initialPrice(symbol);
        BigDecimal lastPrice = engine.lastPrice(symbol);

        Map<String, String> strategyOf = new LinkedHashMap<>();
        Map<String, Integer> decisionsOf = new HashMap<>();
        for (TradingAgent agent : setup.agents) {
            strategyOf.put(agent.id(), agent.strategyName());
            decisionsOf.put(agent.id(), agent.decisionCount());
        }

        List<Trade> trades = new ArrayList<>(engine.getTradeLog());
        Map<String, Integer> buyCount = new HashMap<>();
        Map<String, Integer> sellCount = new HashMap<>();
        for (Trade trade : trades) {
            buyCount.merge(trade.getBuyerId(), 1, Integer::sum);
            sellCount.merge(trade.getSellerId(), 1, Integer::sum);
        }
        Map<String, Integer> orderCount = new HashMap<>();
        for (Order order : engine.getAllOrders()) {
            orderCount.merge(order.getOwnerId(), 1, Integer::sum);
        }

        System.out.println();
        System.out.println(String.format(Locale.ROOT,
                "  %-14s %-10s %9s %9s %9s %7s %6s %6s",
                "账户", "策略", "收益率", "最大回撤", "胜率", "平仓", "买", "卖"));

        for (Account account : accounts) {
            String owner = account.getOwnerId();
            BigDecimal equity = account.totalEquity(lastPrices);
            BigDecimal ret = account.returnRate(lastPrices);
            BigDecimal mdd = tracker.maxDrawdownRate(owner);
            BigDecimal win = tracker.winRate(owner);
            int closed = tracker.closedTrades(owner);
            int buys = buyCount.getOrDefault(owner, 0);
            int sells = sellCount.getOrDefault(owner, 0);

            System.out.println(String.format(Locale.ROOT,
                    "  %-14s %-10s %8s%% %8s%% %8s%% %7d %6d %6d",
                    padRight(owner, 8), padRight(strategyOf.getOrDefault(owner, "被动挂单"), 8),
                    pct(ret), pct(mdd), pct(win), closed, buys, sells));

            rows.add(String.join(",",
                    runId,
                    String.valueOf(durationSec),
                    String.valueOf(intervalMs),
                    owner,
                    strategyOf.getOrDefault(owner, "被动挂单"),
                    account.getInitialBalance().toPlainString(),
                    equity.toPlainString(),
                    pct(ret),
                    pct(mdd),
                    pct(win),
                    String.valueOf(closed),
                    String.valueOf(buys),
                    String.valueOf(sells),
                    String.valueOf(orderCount.getOrDefault(owner, 0)),
                    String.valueOf(decisionsOf.getOrDefault(owner, 0)),
                    String.valueOf(account.getTotalPosition(symbol)),
                    account.getCash().toPlainString(),
                    openPrice.toPlainString(),
                    (lastPrice == null ? "" : lastPrice.toPlainString()),
                    String.valueOf(trades.size())));
        }

        System.out.println("  全市场成交 " + trades.size() + " 笔，最新价 " + engine.lastPrice(symbol));

        // 主实验额外导出一份成交流水，用来画价格走势
        if ("main".equals(runId)) {
            List<String> trows = new ArrayList<>();
            trows.add("seq,symbol,price,quantity,buyer,seller");
            for (Trade trade : trades) {
                trows.add(trade.getSequence() + "," + trade.getSymbol() + ","
                        + trade.getPrice().toPlainString() + "," + trade.getQuantity() + ","
                        + trade.getBuyerId() + "," + trade.getSellerId());
            }
            write(out.resolve("main-trades.csv"), trows);
        }
    }

    private static String pct(BigDecimal ratio) {
        return ratio.multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    private static String padRight(String text, int width) {
        StringBuilder sb = new StringBuilder(text);
        int visual = text.codePoints().map(cp -> cp > 0x2E80 ? 2 : 1).sum();
        while (visual < width) {
            sb.append(' ');
            visual++;
        }
        return sb.toString();
    }

    /** 写 CSV，带 UTF-8 BOM，Excel 双击打开不乱码，CRLF 换行 */
    private static void write(Path path, List<String> lines) throws IOException {
        StringBuilder sb = new StringBuilder("\ufeff");
        for (String line : lines) {
            sb.append(line).append("\r\n");
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }
}
