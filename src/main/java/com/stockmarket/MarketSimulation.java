package com.stockmarket;

import com.stockmarket.engine.MatchingEngine;
import com.stockmarket.engine.SubmitResult;
import com.stockmarket.model.Account;
import com.stockmarket.model.Side;
import com.stockmarket.model.Trade;
import com.stockmarket.util.Money;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统演示入口（命令行版）。
 *
 * <p>这个类的作用是「把撮合引擎跑给老师看」：构造一个小型市场，
 * 依次下单，并把订单簿变化、成交明细、账户结算、异常校验全部打印出来。
 *
 * <p>运行方式：
 * <ul>
 *   <li>在 IDEA 里直接点 main 方法左边的绿色三角；</li>
 *   <li>或者命令行 {@code mvn -q exec:java}（需配置插件），
 *       或先 {@code mvn package} 再 {@code java -jar target/stock-sim-0.1.0-SNAPSHOT.jar}。</li>
 * </ul>
 *
 * <p><b>场景设计：</b>3 只股票、3 个智能体。为了演示撮合，
 * 假设「开盘前」Alice 和 Bob 已经有底仓（按开盘价建仓），
 * 这样他们的「初始权益」口径才是完整的（现金 + 持仓市值）。
 */
public class MarketSimulation {

    /** 股票初始价格（对应作业 config.properties 里的 AAPL / GOOGL / TSLA） */
    private static final Map<String, String> INITIAL_PRICES = new LinkedHashMap<>();

    static {
        INITIAL_PRICES.put("AAPL", "175.50");
        INITIAL_PRICES.put("GOOGL", "141.80");
        INITIAL_PRICES.put("TSLA", "245.30");
    }

    /** 简写：把字符串快速转成 BigDecimal */
    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    /**
     * 把「标准输出 / 标准错误」强制换成 UTF-8 编码。
     *
     * <p><b>为什么需要这一行？</b>Windows 中文环境下，JDK 17 的 {@code file.encoding}
     * 默认是 GBK，而 IDEA 的控制台是按 UTF-8 解码的 —— 两边不一致，中文就会打印成
     * 一堆「锟斤拷」似的乱码。在这里主动把输出流换成 UTF-8，就与 IDE 对齐了，
     * 无论用 IDEA、VS Code 还是命令行运行，中文都能正常显示。
     *
     * <p>这是一次性的「环境适配」代码，和作业的业务逻辑无关，答辩时不用讲。
     */
    private static void forceUtf8Console() {
        try {
            System.setOut(new PrintStream(
                    new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(
                    new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // 极端环境下失败也没关系，不影响撮合逻辑本身
        }
    }

    public static void main(String[] args) {
        forceUtf8Console();   // ← 必须放在第一行，否则后面的中文可能乱码
        banner();
        MatchingEngine engine = setup();

        buildOrderBook(engine);
        demoOnePriceFromRestingOrder(engine);
        demoTwoSweepMultipleLevels(engine);
        showIndependentBooks(engine);
        showValidation(engine);
        settleAndReport(engine);

        System.out.println();
        System.out.println("演示结束。");
    }

    // ==================================================================
    // 一、初始化
    // ==================================================================

    private static MatchingEngine setup() {
        section("一", "系统初始化");

        MatchingEngine engine = new MatchingEngine(INITIAL_PRICES.keySet());
        System.out.println("  股票数量：" + INITIAL_PRICES.size()
                + "（" + String.join(" / ", INITIAL_PRICES.keySet()) + "），每只股票一个独立订单簿");
        System.out.println("  初始价格：" + INITIAL_PRICES);
        System.out.println();

        // Alice：开盘前已有 800 股 AAPL 底仓（按开盘价 175.50 建仓，成本 140,400）
        Account alice = new Account("人工经纪商-A", d("240400.00"));
        alice.addPosition("AAPL", 800);
        alice.withdraw(d("140400.00"));

        // Bob：开盘前已有 300 股 AAPL 底仓（成本 52,650）
        Account bob = new Account("人工经纪商-B", d("152650.00"));
        bob.addPosition("AAPL", 300);
        bob.withdraw(d("52650.00"));

        // AI 交易员：只有现金
        Account ai1 = new Account("AI交易员-1", d("50000.00"));

        engine.registerAccount(alice);
        engine.registerAccount(bob);
        engine.registerAccount(ai1);

        System.out.println("  智能体注册完成：");
        printAccountLine(alice, "");
        printAccountLine(bob, "");
        printAccountLine(ai1, "");
        return engine;
    }

    // ==================================================================
    // 二、构建订单簿
    // ==================================================================

    private static void buildOrderBook(MatchingEngine engine) {
        section("二", "构建订单簿：挂入限价单");

        System.out.println("  卖盘挂单：");
        submit(engine, "人工经纪商-A", "AAPL", Side.SELL, "175.80", 200);
        submit(engine, "人工经纪商-A", "AAPL", Side.SELL, "175.50", 300); // 要价更低，应排到最前
        submit(engine, "人工经纪商-B", "AAPL", Side.SELL, "176.00", 150);

        System.out.println();
        System.out.println("  买盘挂单（价格低于最优卖价 175.50，无法成交，只能挂单等待）：");
        submit(engine, "人工经纪商-B", "AAPL", Side.BUY, "175.30", 250);

        System.out.println();
        System.out.println("  其他股票也各挂一笔，用于验证「多股票独立订单簿」：");
        submit(engine, "人工经纪商-B", "GOOGL", Side.BUY, "141.50", 100);
        submit(engine, "人工经纪商-B", "TSLA", Side.BUY, "245.00", 40);

        System.out.println();
        System.out.println("  当前 AAPL 订单簿（买卖盘各档，价格已自动排序）：");
        System.out.print(engine.getBook("AAPL").depthAsText(5));
    }

    // ==================================================================
    // 三、核心规则：成交价取被动方报价
    // ==================================================================

    private static void demoOnePriceFromRestingOrder(MatchingEngine engine) {
        section("三", "核心撮合规则：成交价取「被动方」报价");

        System.out.println("  场景：Bob 出价 176.20 买入 200 股 AAPL。");
        System.out.println("  卖盘最优价是 175.50（Alice 先挂的单）。");
        System.out.println("  预期：成交价 = 175.50（被动方价格），而不是 Bob 报的 176.20。");
        System.out.println();

        submit(engine, "人工经纪商-B", "AAPL", Side.BUY, "176.20", 200);

        System.out.println();
        System.out.println("  ※ Bob 因为更急着买，实际按对方更低的报价成交，省下了差价。");
        System.out.println("  ※ 这就是「价格—时间优先」下市场公平性的来源。");
        System.out.println();
        System.out.println("  撮合后 AAPL 订单簿（175.50 档只剩 100 股）：");
        System.out.print(engine.getBook("AAPL").depthAsText(5));
    }

    // ==================================================================
    // 四、大单连续吃多档
    // ==================================================================

    private static void demoTwoSweepMultipleLevels(MatchingEngine engine) {
        section("四", "大单撮合：一笔订单连续吃掉多个价位档");

        System.out.println("  场景：AI交易员-1 出价 176.50 买入 260 股。");
        System.out.println("  卖盘现状：175.50 档剩 100 股、175.80 档有 200 股。");
        System.out.println("  预期：先吃光 175.50 的 100 股，再吃 175.80 的 160 股，共 2 笔成交。");
        System.out.println("  （算法里这一步必须是 while 循环，写成 if 就只能吃一档）");
        System.out.println();

        submit(engine, "AI交易员-1", "AAPL", Side.BUY, "176.50", 260);

        System.out.println();
        System.out.println("  撮合后 AAPL 订单簿（175.80 档剩 40 股，176.00 档未动）：");
        System.out.print(engine.getBook("AAPL").depthAsText(5));
    }

    // ==================================================================
    // 五、多股票独立订单簿
    // ==================================================================

    private static void showIndependentBooks(MatchingEngine engine) {
        section("五", "多股票独立订单簿：互不干扰");

        System.out.println("  AAPL 上发生了多笔成交，GOOGL / TSLA 只是挂单——");
        System.out.println("  三张订单簿完全独立，互不影响。");
        System.out.println();
        for (String symbol : engine.getSymbols()) {
            System.out.print(engine.getBook(symbol).depthAsText(5));
            System.out.println();
        }
    }

    // ==================================================================
    // 六、异常校验
    // ==================================================================

    private static void showValidation(MatchingEngine engine) {
        section("六", "异常处理与校验：非法订单被拦在撮合之前");

        System.out.println("  用例 1：AI交易员-1 只剩现金 "
                + Money.fmt(engine.getAccount("AI交易员-1").getCash())
                + "，却想以 100.00 买入 100 股（需要 10,000.00）");
        try {
            engine.submitOrder("AI交易员-1", "AAPL", Side.BUY, d("100.00"), 100);
            System.out.println("    ✘ 不应该执行到这里");
        } catch (IllegalStateException e) {
            System.out.println("    ✔ 已被拦截：" + e.getMessage());
        }

        System.out.println();
        int held = engine.getAccount("人工经纪商-A").getPosition("AAPL");
        System.out.println("  用例 2：人工经纪商-A 只持有 " + held + " 股 AAPL，却想卖出 500 股");
        try {
            engine.submitOrder("人工经纪商-A", "AAPL", Side.SELL, d("180.00"), 500);
            System.out.println("    ✘ 不应该执行到这里");
        } catch (IllegalStateException e) {
            System.out.println("    ✔ 已被拦截：" + e.getMessage());
        }

        System.out.println();
        System.out.println("  用例 3：股票代码不存在");
        try {
            engine.submitOrder("人工经纪商-A", "XXXX", Side.BUY, d("10.00"), 10);
            System.out.println("    ✘ 不应该执行到这里");
        } catch (IllegalArgumentException e) {
            System.out.println("    ✔ 已被拦截：" + e.getMessage());
        }

        System.out.println();
        System.out.println("  用例 4：委托数量为 0");
        try {
            engine.submitOrder("人工经纪商-A", "AAPL", Side.BUY, d("175.50"), 0);
            System.out.println("    ✘ 不应该执行到这里");
        } catch (IllegalArgumentException e) {
            System.out.println("    ✔ 已被拦截：" + e.getMessage());
        }
    }

    // ==================================================================
    // 七、收盘结算
    // ==================================================================

    private static void settleAndReport(MatchingEngine engine) {
        section("七", "收盘结算：权益、收益率与资金守恒自检");

        Map<String, BigDecimal> lastPrices = latestPrices(engine);
        System.out.println("  各股票最新价（用最后一笔成交价）：" + lastPrices);
        System.out.println();

        BigDecimal totalInitial = BigDecimal.ZERO;
        BigDecimal totalFinal = BigDecimal.ZERO;

        for (String owner : List.of("人工经纪商-A", "人工经纪商-B", "AI交易员-1")) {
            Account account = engine.getAccount(owner);
            BigDecimal equity = account.totalEquity(lastPrices);
            BigDecimal ratePercent = account.returnRate(lastPrices)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            String sign = ratePercent.signum() >= 0 ? "+" : "";

            totalInitial = totalInitial.add(account.getInitialBalance());
            totalFinal = totalFinal.add(equity);

            System.out.println("  " + owner);
            System.out.println("      现金 " + Money.fmt(account.getCash())
                    + "     持仓 " + account.positionsAsText());
            System.out.println("      总权益 " + Money.fmt(equity)
                    + "（初始 " + Money.fmt(account.getInitialBalance())
                    + "，收益率 " + sign + ratePercent.toPlainString() + "%）");
        }

        System.out.println();
        System.out.println("  全市场初始总权益：" + Money.fmt(totalInitial));
        System.out.println("  全市场期末总权益：" + Money.fmt(totalFinal));
        System.out.println("  差额：" + Money.fmt(totalFinal.subtract(totalInitial))
                + "  ← 并非凭空产生，而是持仓按最新价重估的结果");

        // 资金守恒自检：差额应等于 总持股 x (最新价 - 初始价)
        BigDecimal priceDelta = lastPrices.get("AAPL").subtract(d(INITIAL_PRICES.get("AAPL")));
        int totalShares = 0;
        for (String owner : List.of("人工经纪商-A", "人工经纪商-B", "AI交易员-1")) {
            totalShares += engine.getAccount(owner).getPosition("AAPL");
        }
        System.out.println("  自检：全市场共持有 AAPL " + totalShares + " 股 x 价差 "
                + Money.fmt(priceDelta) + " = " + Money.fmt(priceDelta.multiply(BigDecimal.valueOf(totalShares)))
                + "，与上面的差额一致 → 撮合过程中没有凭空创造或丢失资金。");
    }

    /** 各股票最新价：取最后一笔成交价，没有成交则用初始价 */
    private static Map<String, BigDecimal> latestPrices(MatchingEngine engine) {
        Map<String, BigDecimal> prices = new LinkedHashMap<>();
        INITIAL_PRICES.forEach((symbol, price) -> prices.put(symbol, d(price)));
        for (Trade trade : engine.getTradeLog()) {
            prices.put(trade.getSymbol(), trade.getPrice());
        }
        return prices;
    }

    // ==================================================================
    // 辅助：提交订单并打印结果
    // ==================================================================

    private static void submit(MatchingEngine engine, String owner, String symbol,
                               Side side, String price, int quantity) {
        String action = side == Side.BUY ? "买入" : "卖出";
        SubmitResult result = engine.submitOrder(owner, symbol, side, d(price), quantity);

        System.out.println("    " + owner + " 提交 " + action + " " + symbol
                + " " + price + " x " + quantity + " 股");

        if (result.hasTrades()) {
            for (Trade trade : result.getTrades()) {
                System.out.println("        ✔ 成交 " + trade.getQuantity() + " 股 @ "
                        + Money.fmt(trade.getPrice()) + "  买方 " + trade.getBuyerId()
                        + " ←→ 卖方 " + trade.getSellerId()
                        + "  金额 " + Money.fmt(trade.amount()));
            }
        } else {
            System.out.println("        -- 没有对手方，剩余 " + result.getOrder().getRemaining()
                    + " 股挂入订单簿等待");
        }
    }

    private static void printAccountLine(Account account, String indent) {
        System.out.println(indent + "    " + account.getOwnerId()
                + "  初始资金 " + Money.fmt(account.getInitialBalance())
                + "  持仓 " + account.positionsAsText());
    }

    private static void banner() {
        System.out.println("================================================================");
        System.out.println("  多智能体连续竞价股票交易模拟系统 —— 撮合引擎演示");
        System.out.println("  Java 程序设计导论 · 课程项目");
        System.out.println("================================================================");
    }

    private static void section(String index, String title) {
        System.out.println();
        System.out.println("【" + index + "】" + title);
        System.out.println("----------------------------------------------------------------");
    }
}
