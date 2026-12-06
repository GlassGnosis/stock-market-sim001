package com.stockmarket.agent.llm;

import com.stockmarket.agent.AbstractRuleAgent;
import com.stockmarket.agent.AgentDecision;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Side;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 大模型交易员：把盘面和持仓写成一段话，问模型「买、卖还是不动」。
 *
 * <p>和其他三个策略的区别只有一处：决策不是算出来的，是问出来的。
 * 其余部分（看行情、管节奏、下单）完全一样，因为它同样继承
 * {@link AbstractRuleAgent}——这就是把「决策」和「执行」拆开的好处。
 *
 * <p>模型回复不一定靠谱，所以这里定了死规矩：只认三种格式，
 * 认不出来就当这轮不动，绝不让一句含糊的话变成一笔真订单。
 */
public class LlmTradingAgent extends AbstractRuleAgent {

    /** 匹配 BUY / SELL（也接受中文「买入」「卖出」），后面跟价格和数量 */
    private static final Pattern ORDER = Pattern.compile(
            "(?i)(BUY|SELL|买入|卖出)\\s*[:：]?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*[,，\\s]\\s*([0-9]+)");

    private static final int MAX_QUANTITY = 1000;

    private final LlmClient client;

    public LlmTradingAgent(String id, MatchingEngine engine, String symbol, LlmClient client) {
        super(id, engine, symbol);
        this.client = client;
    }

    @Override
    public String strategyName() {
        return "大模型";
    }

    @Override
    protected AgentDecision doDecide() {
        BigDecimal last = lastPrice();
        if (last == null) {
            note("还没有行情，先不问");
            return null;
        }

        String prompt = buildPrompt();
        try {
            String answer = client.chat(prompt);
            AgentDecision decision = parse(answer);
            if (decision == null) {
                note("模型说：" + shorten(answer));
            } else {
                note("模型建议 " + decision.side() + " " + Money.fmt(decision.price()));
            }
            return decision;
        } catch (Exception e) {
            note("调用失败，这轮不动：" + shorten(String.valueOf(e.getMessage())));
            return null;
        }
    }

    private String buildPrompt() {
        BookSnapshot book = engine.snapshot(getSymbol(), 1);
        Account account = account();
        List<BigDecimal> history = history();

        StringBuilder sb = new StringBuilder();
        sb.append("你是一名股票交易员，只能做限价单。\n");
        sb.append("股票 ").append(getSymbol())
                .append("，最新成交价 ").append(Money.fmt(lastPrice())).append("。\n");
        sb.append("买一 ").append(book.bestBid() == null ? "无" : Money.fmt(book.bestBid()))
                .append("，卖一 ").append(book.bestAsk() == null ? "无" : Money.fmt(book.bestAsk()))
                .append("。\n");
        sb.append("持仓 ").append(position()).append(" 股，可用现金 ")
                .append(Money.fmt(account.getCash())).append(" 元。\n");

        sb.append("最近成交价：");
        int from = Math.max(0, history.size() - 6);
        for (int i = from; i < history.size(); i++) {
            sb.append(Money.fmt(history.get(i))).append(' ');
        }
        sb.append("\n\n请决定买、卖还是不动。只输出一行，格式必须是下面三者之一：\n");
        sb.append("BUY 价格 数量\nSELL 价格 数量\nHOLD\n");
        sb.append("不要解释，不要多余文字。");
        return sb.toString();
    }

    /**
     * 解析模型回复。认不出来就返回 null（这一轮不动）。
     *
     * <p>单独抽成静态方法是为了能直接测：
     * 给一串文字，看它到底会不会乱下单。
     */
    public static AgentDecision parse(String answer) {
        if (answer == null || answer.isBlank()) {
            return null;
        }
        Matcher matcher = ORDER.matcher(answer);
        if (!matcher.find()) {
            return null;
        }

        String word = matcher.group(1).toUpperCase();
        Side side = word.startsWith("B") || word.equals("买入") ? Side.BUY : Side.SELL;

        BigDecimal price;
        int quantity;
        try {
            price = new BigDecimal(matcher.group(2));
            quantity = Integer.parseInt(matcher.group(3));
        } catch (NumberFormatException e) {
            return null;
        }

        if (price.signum() <= 0 || quantity <= 0 || quantity > MAX_QUANTITY) {
            return null;
        }
        return new AgentDecision(side, price, quantity, "模型建议 " + side);
    }

    private static String shorten(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').trim();
        return oneLine.length() <= 24 ? oneLine : oneLine.substring(0, 24) + "…";
    }
}
