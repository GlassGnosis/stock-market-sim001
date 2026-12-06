package com.stockmarket.agent;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.SubmitResult;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 智能体调度器：每个智能体一个线程，各自按自己的节奏下单。
 *
 * <p>这就是作业里「多线程」那一项。为什么非要真开线程，而不是在主循环里
 * 依次问每个智能体「你要不要下单」？因为并发才是这个项目的重点：
 * 三个智能体可能在同一个瞬间都想买，撮合引擎必须扛得住。
 * 用线程跑，才能真的测出锁有没有漏。
 *
 * <p>线程模型很简单：
 * <pre>
 *   线程1: sleep → 决策 → 下单 → sleep → ...
 *   线程2: sleep → 决策 → 下单 → ...
 *   线程3: sleep → 决策 → 下单 → ...
 * </pre>
 * 下单这一步进的是 {@code MatchingEngine} 的同步方法，所以真正撮合时是串行的，
 * 但「想」的过程是并行的。
 */
public class AgentRunner {

    /** 界面上显示的一行智能体状态 */
    public record AgentStatus(String id, String strategy, String symbol,
                              String thought, int decisions, boolean running) {
    }

    /** 一条动作日志 */
    public record LogEntry(String time, String agentId, String text, boolean success) {
    }

    private static final int MAX_LOGS = 300;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final MatchingEngine engine;

    /** 两次决策之间的间隔，可以在运行时改（界面上的速度档位） */
    private volatile long intervalMillis;

    private final List<TradingAgent> agents = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();
    private final List<LogEntry> logs = new CopyOnWriteArrayList<>();

    private volatile boolean running;
    private volatile boolean paused;

    /**
     * @param intervalMillis 每个智能体两次决策之间隔多久
     */
    public AgentRunner(MatchingEngine engine, long intervalMillis) {
        this.engine = engine;
        this.intervalMillis = Math.max(300, intervalMillis);
    }

    public void add(TradingAgent agent) {
        if (agent != null) {
            agents.add(agent);
        }
    }

    public List<TradingAgent> agents() {
        return List.copyOf(agents);
    }

    public long intervalMillis() {
        return intervalMillis;
    }

    /** 调整节奏：连着跑的时候调慢一点，单步讲解的时候调快一点 */
    public void setIntervalMillis(long millis) {
        this.intervalMillis = Math.max(300, millis);
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    /** 启动：每个智能体一条线程，线程名带上它的 id，出问题时好定位 */
    public void start() {
        if (running) {
            return;
        }
        running = true;
        paused = false;
        threads.clear();
        for (TradingAgent agent : agents) {
            Thread thread = new Thread(() -> loop(agent), "agent-" + agent.id());
            thread.setDaemon(true);
            threads.add(thread);
            thread.start();
        }
    }

    /** 停止：打断所有线程并等它们退出 */
    public void stop() {
        running = false;
        for (Thread thread : threads) {
            thread.interrupt();
        }
        for (Thread thread : threads) {
            try {
                thread.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        threads.clear();
    }

    private void loop(TradingAgent agent) {
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(intervalMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (!running) {
                return;
            }
            if (paused) {
                continue;
            }
            actOnce(agent);
        }
    }

    /**
     * 让一个智能体走一轮「决策 → 下单」，结果写进日志。
     *
     * <p>线程里调它，单步调试也调它，保证两条路径走的是同一段代码。
     *
     * @return 这一轮做了什么；没动手返回 null
     */
    public LogEntry actOnce(TradingAgent agent) {
        try {
            AgentDecision decision = agent.decide();
            if (decision == null) {
                return null;
            }
            SubmitResult result = engine.submitOrder(agent.id(), agent.symbol(),
                    decision.side(), decision.price(), decision.quantity());

            String action = decision.side().name().equals("BUY") ? "买入" : "卖出";
            String text = action + " " + decision.quantity() + " 股 @ "
                    + Money.fmt(decision.price())
                    + "，成交 " + result.getTrades().size() + " 笔"
                    + "，订单 " + result.getOrder().getStatus();
            LogEntry entry = new LogEntry(LocalTime.now().format(TIME), agent.id(), text, true);
            append(entry);
            return entry;
        } catch (RuntimeException e) {
            LogEntry entry = new LogEntry(LocalTime.now().format(TIME), agent.id(),
                    "下单被拒：" + e.getMessage(), false);
            append(entry);
            return entry;
        }
    }

    /** 所有智能体各走一轮（「单步」按钮用） */
    public void stepAll() {
        for (TradingAgent agent : agents) {
            actOnce(agent);
        }
    }

    private void append(LogEntry entry) {
        logs.add(entry);
        while (logs.size() > MAX_LOGS) {
            logs.remove(0);
        }
    }

    /** 最近的日志，最新的在前 */
    public List<LogEntry> recentLogs(int limit) {
        List<LogEntry> all = new ArrayList<>(logs);
        int from = Math.max(0, all.size() - limit);
        List<LogEntry> tail = new ArrayList<>(all.subList(from, all.size()));
        java.util.Collections.reverse(tail);
        return tail;
    }

    public List<AgentStatus> statuses() {
        List<AgentStatus> list = new ArrayList<>();
        for (TradingAgent agent : agents) {
            list.add(new AgentStatus(agent.id(), agent.strategyName(), agent.symbol(),
                    agent.lastThought(), agent.decisionCount(), running));
        }
        return list;
    }
}
