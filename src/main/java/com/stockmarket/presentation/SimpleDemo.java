package com.stockmarket.presentation;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.business.model.Trade;

import java.math.BigDecimal;
import java.util.List;

/**
 * 汇报用的简化示范 —— 只演示一笔成交。
 *
 * <p>和 {@link ConsoleView} 的区别：那边是完整功能演示（订单簿、行情广播、校验、
 * 绩效排名、CSV 落盘，九个章节），跑一次刷满一屏；这边只留最核心的一条线：
 * 挂卖单 → 买方下单 → 成交 → 看账。
 *
 * <p><b>只有一个 main，没有 AI。</b>账户是两个手写名字的普通账户，
 * 下单动作是代码里写死的。智能体（策略、LLM 决策）是第 8—10 周的内容，
 * 现在还没做，所以这里不出现任何「智能体」「AI 交易员」的说法。
 *
 * <p>运行方式：在 IDEA 里右键这个文件 → 运行，或运行配置选 {@code SimpleDemo}。
 */
public class SimpleDemo {

    /** 只演示一只股票 */
    private static final String SYMBOL = "AAPL";

    /** 开盘参考价，用于给 Alex 的底仓记账 */
    private static final BigDecimal OPEN_PRICE = new BigDecimal("175.50");

    public static void main(String[] args) {
        ConsoleView.forceUtf8Console();   // Windows 控制台中文乱码的适配
        new SimpleDemo().run();
    }

    private void run() {
        MatchingEngine engine = new MatchingEngine(List.of(SYMBOL));

        banner();

        // ---------- 1. 两个账户 ----------
        step("1", "开两个账户");

        Account bob = new Account("Bob", new BigDecimal("100000.00"));
        Account alex = new Account("Alex", new BigDecimal("100000.00"));
        // Alex 开盘前就有 500 股，按 175.50 的成本从现金里扣掉，账才对得上
        alex.addPosition(SYMBOL, 500);
        alex.withdraw(OPEN_PRICE.multiply(BigDecimal.valueOf(500)));

        engine.registerAccount(bob);
        engine.registerAccount(alex);

        printAccount(bob);
        printAccount(alex);

        // ---------- 2. 挂卖单 ----------
        step("2", "Alex 挂卖单：" + SYMBOL + " 175.50 卖 300 股");

        engine.submitOrder("Alex", SYMBOL, Side.SELL, OPEN_PRICE, 300);
        System.out.println("    卖盘上还没有别的单，这笔先挂在订单簿里等买家。");

        // ---------- 3. 买方下单，成交 ----------
        step("3", "Bob 下单：" + SYMBOL + " 176.00 买 200 股");

        SubmitResult result = engine.submitOrder(
                "Bob", SYMBOL, Side.BUY, new BigDecimal("176.00"), 200);

        BigDecimal amount = BigDecimal.ZERO;
        for (Trade trade : result.getTrades()) {
            amount = amount.add(trade.amount());
            System.out.println("    成交 " + trade.getQuantity() + " 股 @ "
                    + Money.fmt(trade.getPrice()));
        }
        System.out.println("    成交价是 Alex 挂的 175.50，不是 Bob 报的 176.00。");
        System.out.println("    谁先挂在订单簿上，就按谁的价成交 —— 这就是「被动方定价」。");
        System.out.println("    Bob 付 " + Money.fmt(amount) + "，Alex 收 " + Money.fmt(amount));

        // ---------- 4. 订单簿 ----------
        step("4", "撮合之后的订单簿");
        System.out.print(engine.getBook(SYMBOL).depthAsText(3));

        // ---------- 5. 账目 ----------
        step("5", "成交之后的账");
        printAccount(bob);
        printAccount(alex);
        System.out.println();
        System.out.println("    Bob：现金少了 " + Money.fmt(amount) + "，多出 200 股。");
        System.out.println("    Alex：现金多了 " + Money.fmt(amount) + "，少了 200 股，"
                + "剩下 100 股还挂在卖盘等买家。");
        System.out.println("    钱和券都对得上，撮合过程中没有凭空生成或丢失东西。");

        System.out.println();
        System.out.println("==== 完 ====");
    }

    // ------------------------------------------------------------------
    // 打印辅助
    // ------------------------------------------------------------------

    private static void printAccount(Account account) {
        // 名字补到固定 6 格，两个账户的「现金」才能对齐
        System.out.println("    " + String.format("%-6s", account.getOwnerId())
                + "现金 " + Money.fmt(account.getCash())
                + "   持仓 " + account.positionsAsText());
    }

    private static void banner() {
        System.out.println("==================================================");
        System.out.println("  简单示范：一笔买单吃掉卖盘");
        System.out.println("  表示层 SimpleDemo  →  业务层 撮合引擎");
        System.out.println("==================================================");
    }

    private static void step(String index, String title) {
        System.out.println();
        System.out.println("【" + index + "】" + title);
    }
}
