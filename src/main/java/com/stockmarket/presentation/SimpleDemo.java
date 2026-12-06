package com.stockmarket.presentation;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.business.model.Trade;

import java.math.BigDecimal;
import java.util.List;


public class SimpleDemo {


    private static final String SYMBOL = "AAPL";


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
        System.out.println("    卖单冻的是股票：500 股里有 300 股被占住，不能再卖第二次。");

        System.out.println();
        printAccount(alex);

        // ---------- 3. 买单挂单，看冻结 ----------
        step("3", "Bob 挂一张买不到的买单：" + SYMBOL + " 170.00 买 100 股");

        BigDecimal lowPrice = new BigDecimal("170.00");
        int lowQty = 100;
        SubmitResult pending = engine.submitOrder("Bob", SYMBOL, Side.BUY, lowPrice, lowQty);
        long pendingId = pending.getOrder().getId();
        BigDecimal reserved = lowPrice.multiply(BigDecimal.valueOf(lowQty));

        System.out.println("    170.00 比卖盘的 175.50 低，价格对不上，一股也成交不了。");
        System.out.println("    可这 100 股是要买的，下单这一刻就得先占住 "
                + Money.fmt(reserved) + "（170.00 × 100）。");
        System.out.println("    钱从「可用」挪到「冻结」。注意看：合计那一列一点没变。");

        System.out.println();
        printAccount(bob);

        // ---------- 4. 撤单，看解冻 ----------
        step("4", "不想要了，把这张单撤掉");

        engine.cancelOrder(pendingId);
        System.out.println("    撤单做三件事：从订单簿摘掉、把冻结的钱退回来、状态改成 CANCELLED。");
        System.out.println("    顺序不能反。先摘单再退钱，反过来中间要是出错，");
        System.out.println("    会留下一张钱已经退回来、单还挂在簿上的单子——等于不用付钱就能买。");

        System.out.println();
        printAccount(bob);

        // ---------- 5. 真正成交 ----------
        step("5", "Bob （满足交易金额）：" + SYMBOL + " 176.00 买 200 股");

        BigDecimal limitPrice = new BigDecimal("176.00");
        int buyQty = 200;
        BigDecimal frozenBefore = limitPrice.multiply(BigDecimal.valueOf(buyQty));

        System.out.println("    下单那一刻同样是先冻 " + Money.fmt(frozenBefore)
                + "（176.00 × 200），不是按 175.50 冻。");
        System.out.println("    因为成交价要到撮合的时候才知道，只能先按限价占住上限。");

        SubmitResult result = engine.submitOrder("Bob", SYMBOL, Side.BUY, limitPrice, buyQty);

        BigDecimal amount = BigDecimal.ZERO;
        for (Trade trade : result.getTrades()) {
            amount = amount.add(trade.amount());
            System.out.println("    成交 " + trade.getQuantity() + " 股 @ "
                    + Money.fmt(trade.getPrice()));
        }
        System.out.println("    成交价是 Alex 挂的 175.50，不是 Bob 报的 176.00。");
        System.out.println("    谁先挂在订单簿上，就按谁的价成交 —— 这就是「被动方定价」。");

        BigDecimal refund = frozenBefore.subtract(amount);
        System.out.println("    冻了 " + Money.fmt(frozenBefore) + "，实际只花 " + Money.fmt(amount)
                + "，多的 " + Money.fmt(refund) + " 当场退回可用。");
        System.out.println("    这一步叫 payFromFrozen：冻结里扣掉实付，差额挪回可用。");

        System.out.println();
        printAccount(bob);

        // ---------- 6. 订单簿 ----------
        step("6", "撮合之后的订单簿");
        System.out.print(engine.getBook(SYMBOL).depthAsText(3));

        // ---------- 7. 账目 ----------
        step("7", "成交之后的账");
        printAccount(bob);
        printAccount(alex);
        System.out.println();
        System.out.println("    Bob：可用现金少了 " + Money.fmt(amount) + "，多出 200 股。");
        System.out.println("    Alex：可用现金多了 " + Money.fmt(amount)
                + "，持仓从 500 股变成 300 股，其中 100 股还挂着等买家。");
        System.out.println("    钱和券都对得上，撮合过程中没有凭空生成或丢失东西。");

        System.out.println();
        System.out.println("==== 完 ====");
    }

    // ------------------------------------------------------------------
    // 打印辅助
    // ------------------------------------------------------------------

    private static void printAccount(Account account) {
        // 名字补到固定 6 格、金额补到 11 格，两个账户才能对齐
        System.out.println("    " + String.format("%-6s", account.getOwnerId())
                + "可用 " + String.format("%-11s", Money.fmt(account.getCash()))
                + "冻结 " + String.format("%-11s", Money.fmt(account.getFrozenCash()))
                + "合计 " + String.format("%-11s", Money.fmt(account.getTotalCash()))
                + "持仓 " + account.positionsAsText());
    }

    private static void banner() {
        System.out.println("==================================================");
        System.out.println("  简单示范：挂单冻结、撤单解冻、成交扣款");
        System.out.println("  表示层 SimpleDemo  →  业务层 撮合引擎");
        System.out.println("==================================================");
    }

    private static void step(String index, String title) {
        System.out.println();
        System.out.println("【" + index + "】" + title);
    }
}
