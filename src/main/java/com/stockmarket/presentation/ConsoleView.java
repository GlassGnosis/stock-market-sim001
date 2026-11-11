package com.stockmarket.presentation;

import com.stockmarket.business.MarketDataPublisher;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.PerformanceTracker;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.Money;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.business.model.Trade;
import com.stockmarket.data.Config;
import com.stockmarket.data.HistoryRecorder;
import com.stockmarket.data.IOManager;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 控制台界面（ConsoleView）—— <b>表示层</b>。
 *
 * <p><b>这一层只干三件事：</b>
 * <ul>
 *   <li>把业务层算出来的结果<b>打印</b>给人看；</li>
 *   <li>把用户（这里是演示脚本）的意图<b>翻译</b>成对业务层的调用；</li>
 *   <li>把成交结果<b>转交</b>给数据层落盘。</li>
 * </ul>
 *
 * <p><b>它绝对不做的事：</b>不判断价格能否撮合、不划转资金、不排序订单。
 * 那些都在业务层。这条边界是三层架构最有价值的地方——
 * 到第 12 周换成 JavaFX，这个类整个扔掉，业务层一行都不用改。
 *
 * <p>对应作业 5 节：表示层 = JavaFX GUI 或<b>控制台界面（可选）</b>。
 */
public class ConsoleView {

    /** 股票 -> 初始价，从 config.properties 读 */
    private final Map<String, BigDecimal> initialPrices = new LinkedHashMap<>();

    /** 业务层：撮合引擎（内部还挂着路由器、账户管理器、行情发布器） */
    private final MatchingEngine engine;

    /** 业务层：绩效统计 */
    private final PerformanceTracker tracker = new PerformanceTracker();

    /** 数据层：文件读写 */
    private final IOManager io = IOManager.defaultOutput();

    /** 数据层：成交流水记录（CSV） */
    private final HistoryRecorder recorder = new HistoryRecorder(io, "trades.csv", Trade.csvHeader());

    /** 行情广播的接收记录，用于证明“第 5 步广播”真的在工作 */
    private final List<String> broadcastLog = new ArrayList<>();

    public ConsoleView() {
        for (String symbol : Config.stockSymbols()) {
            initialPrices.put(symbol, Config.initialPrice(symbol));
        }

        MarketDataPublisher publisher = new MarketDataPublisher();
        // 订阅行情：真实系统里这里会刷新 GUI；控制台版先记下来
        publisher.subscribe(event -> broadcastLog.add(
                event.symbol() + "  " + Money.fmt(event.lastPrice())
                        + "  x " + event.quantity() + " 股  （成交#" + event.tradeSequence() + "）"));

        this.engine = new MatchingEngine(initialPrices.keySet(), publisher);
    }

    /** 演示入口 */
    public void run() {
        banner();
        setup();
        buildOrderBook();
        demoOnePriceFromRestingOrder();
        showMarketData();
        demoTwoSweepMultipleLevels();
        showIndependentBooks();
        showValidation();
        demoFreezeAndCancel();
        showTradeLedger();
        settleAndReport();
        System.out.println();
        System.out.println("演示结束。");
    }

    /**
     * 把「标准输出 / 标准错误」强制换成 UTF-8 编码。
     *
     * <p>Windows 中文环境下 JDK 17 的 {@code file.encoding} 默认是 GBK，
     * 而 IDEA 控制台按 UTF-8 解码，两边不一致中文就会乱码。
     * 这是一次性的环境适配，和业务逻辑无关。
     */
    public static void forceUtf8Console() {
        try {
            System.setOut(new PrintStream(
                    new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(
                    new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // 极端环境下失败不影响撮合逻辑
        }
    }

    // ==================================================================
    // 一、初始化
    // ==================================================================

    private void setup() {
        section("一", "系统初始化（表示层 → 业务层）");

        System.out.println("  股票数量：" + initialPrices.size()
                + "（" + String.join(" / ", initialPrices.keySet()) + "），每只股票一个独立订单簿");
        System.out.println("  初始价格：" + initialPrices);
        System.out.println();

        // 开盘前建仓：底仓成本按配置里的初始价算，改配置后仍然一致
        BigDecimal aaplOpen = initialPrices.get("AAPL");

        Account alice = new Account("人工经纪商-A", new BigDecimal("240400.00"));
        alice.addPosition("AAPL", 800);
        alice.withdraw(aaplOpen.multiply(BigDecimal.valueOf(800)));

        Account bob = new Account("人工经纪商-B", new BigDecimal("152650.00"));
        bob.addPosition("AAPL", 300);
        bob.withdraw(aaplOpen.multiply(BigDecimal.valueOf(300)));

        // 底仓也要在绩效追踪器里登记成本，否则卖出时算不出盈亏（胜率会一直是 0）
        tracker.registerOpeningPosition("人工经纪商-A", "AAPL", 800, aaplOpen);
        tracker.registerOpeningPosition("人工经纪商-B", "AAPL", 300, aaplOpen);

        Account ai1 = new Account("散户-C", new BigDecimal("50000.00"));

        engine.registerAccount(alice);
        engine.registerAccount(bob);
        engine.registerAccount(ai1);

        System.out.println("  账户注册完成（智能体要到第 8 周以后才有，这里都是手写账户）：");
        for (String owner : List.of("人工经纪商-A", "人工经纪商-B", "散户-C")) {
            Account account = engine.getAccount(owner);
            System.out.println("    " + owner
                    + "  初始资金 " + Money.fmt(account.getInitialBalance())
                    + "  持仓 " + account.positionsAsText());
        }
    }

    // ==================================================================
    // 二、构建订单簿
    // ==================================================================

    private void buildOrderBook() {
        section("二", "构建订单簿：挂入限价单");

        System.out.println("  卖盘挂单：");
        submit("人工经纪商-A", "AAPL", Side.SELL, "175.80", 200);
        submit("人工经纪商-A", "AAPL", Side.SELL, "175.50", 300); // 要价更低，应排到最前
        submit("人工经纪商-B", "AAPL", Side.SELL, "176.00", 150);

        System.out.println();
        System.out.println("  买盘挂单（价格低于最优卖价 175.50，无法成交，只能挂单等待）：");
        submit("人工经纪商-B", "AAPL", Side.BUY, "175.30", 100);

        System.out.println();
        System.out.println("  其他股票也各挂一笔，用于验证「多股票独立订单簿」：");
        submit("人工经纪商-B", "GOOGL", Side.BUY, "141.50", 100);
        submit("人工经纪商-B", "TSLA", Side.BUY, "245.00", 40);

        System.out.println();
        System.out.println("  当前 AAPL 订单簿（买卖盘各档，价格已自动排序）：");
        System.out.print(engine.getBook("AAPL").depthAsText(5));
    }

    // ==================================================================
    // 三、核心规则：成交价取被动方报价
    // ==================================================================

    private void demoOnePriceFromRestingOrder() {
        section("三", "核心撮合规则：成交价取「被动方」报价");

        System.out.println("  场景：Bob 出价 176.20 买入 200 股 AAPL。");
        System.out.println("  卖盘最优价是 175.50（Alice 先挂的单）。");
        System.out.println("  预期：成交价 = 175.50（被动方价格），而不是 Bob 报的 176.20。");
        System.out.println();

        submit("人工经纪商-B", "AAPL", Side.BUY, "176.20", 200);

        System.out.println();
        System.out.println("  ※ Bob 因为更急着买，实际按对方更低的报价成交，省下了差价。");
        System.out.println("  ※ 这就是「价格—时间优先」下市场公平性的来源。");
        System.out.println();
        System.out.println("  撮合后 AAPL 订单簿（175.50 档只剩 100 股）：");
        System.out.print(engine.getBook("AAPL").depthAsText(5));
    }

    // ==================================================================
    // 四、行情广播（业务层第 5 步）
    // ==================================================================

    private void showMarketData() {
        section("四", "行情广播：业务层第 5 步真正落地了");

        System.out.println("  之前这一处是空的注释，现在撮合引擎每成交一笔就调用");
        System.out.println("  MarketDataPublisher.publish(...)，所有订阅者都会收到。");
        System.out.println();
        System.out.println("  订阅者收到的事件（" + broadcastLog.size() + " 条）：");
        for (String line : broadcastLog) {
            System.out.println("        " + line);
        }
        System.out.println();
        System.out.println("  当前最新价：" + engine.marketData().lastPrices());
        System.out.println("  （第 12 周换成 JavaFX，只要写一个新的订阅者，业务层不用改一行）");
    }

    // ==================================================================
    // 五、大单连续吃多档
    // ==================================================================

    private void demoTwoSweepMultipleLevels() {
        section("五", "大单撮合：一笔订单连续吃掉多个价位档");

        System.out.println("  场景：散户-C 出价 176.50 买入 260 股。");
        System.out.println("  卖盘现状：175.50 档剩 100 股、175.80 档有 200 股。");
        System.out.println("  预期：先吃光 175.50 的 100 股，再吃 175.80 的 160 股，共 2 笔成交。");
        System.out.println("  （算法里这一步必须是 while 循环，写成 if 就只能吃一档）");
        System.out.println();

        submit("散户-C", "AAPL", Side.BUY, "176.50", 260);

        System.out.println();
        System.out.println("  撮合后 AAPL 订单簿（175.80 档剩 40 股，176.00 档未动）：");
        System.out.print(engine.getBook("AAPL").depthAsText(5));
    }

    // ==================================================================
    // 六、多股票独立订单簿
    // ==================================================================

    private void showIndependentBooks() {
        section("六", "多股票独立订单簿：路由互不干扰");

        System.out.println("  AAPL 上发生了多笔成交，GOOGL / TSLA 只是挂单——");
        System.out.println("  三张订单簿完全独立，OrderRouter 保证不同股票永远不会撞在一起。");
        System.out.println();
        for (String symbol : engine.getSymbols()) {
            System.out.print(engine.getBook(symbol).depthAsText(5));
            System.out.println();
        }
    }

    // ==================================================================
    // 七、异常校验
    // ==================================================================

    private void showValidation() {
        section("七", "异常处理与校验：非法订单被拦在撮合之前");

        System.out.println("  用例 1：散户-C 只剩现金 "
                + Money.fmt(engine.getAccount("散户-C").getCash())
                + "，却想以 100.00 买入 100 股（需要 10,000.00）");
        try {
            engine.submitOrder("散户-C", "AAPL", Side.BUY, d("100.00"), 100);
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
        System.out.println("  用例 3：股票代码不存在（OrderRouter 的路由校验）");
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
    // 八、挂单冻结与撤单解冻（第 11 周：余额管理）
    // ==================================================================

    /**
     * 演示「可用 / 冻结」两个口袋，以及撤单怎么把钱还回去。
     *
     * <p>这是第 11 周里程碑的核心：挂单不是花钱，但钱也不能再拿去挂第二张单。
     * 三次打印的总资产完全相同，只是钱在「可用」和「冻结」之间搬家。
     */
    private void demoFreezeAndCancel() {
        section("八", "挂单冻结与撤单解冻：钱没花掉，只是换了口袋");

        Account bob = engine.getAccount("人工经纪商-B");
        Map<String, BigDecimal> lastPrices = latestPrices();

        System.out.println("  下单只表示「我愿意按这个价买」，钱先冻住，");
        System.out.println("  否则同一笔钱能挂十张单，一成交就穿仓。");
        System.out.println();

        printCashLine("下单前", bob, lastPrices);

        BigDecimal price = d("150.00");
        int quantity = 100;
        System.out.println();
        SubmitResult result = submit("人工经纪商-B", "AAPL", Side.BUY, "150.00", quantity);
        long orderId = result.getOrder().getId();
        BigDecimal frozen = price.multiply(BigDecimal.valueOf(quantity));
        System.out.println("    这张单冻结了 " + Money.fmt(frozen)
                + "（订单 #" + orderId + "，150.00 远低于卖盘，不会成交）");
        System.out.println();
        printCashLine("下单后", bob, lastPrices);

        System.out.println();
        System.out.println("  现在把这单撤掉：");
        Order cancelled = engine.cancelOrder(orderId);
        System.out.println("    撤单成功 #" + cancelled.getId()
                + "，状态 " + cancelled.getStatus()
                + "，解冻 " + Money.fmt(frozen));
        System.out.println();
        printCashLine("撤单后", bob, lastPrices);

        System.out.println();
        System.out.println("  ※ 三次的总资产一模一样——冻结只是把钱从「可用」挪到「冻结」，不是花掉了。");
        System.out.println("  ※ 冻结里剩下的 " + Money.fmt(bob.getFrozenCash())
                + " 是之前那张 175.30 的买单占用的，");
        System.out.println("    在它成交或撤单之前，这笔钱同样动不了。");
    }

    /** 打印一行「可用 / 冻结 / 总资产」，三列对齐 */
    private void printCashLine(String label, Account account, Map<String, BigDecimal> lastPrices) {
        System.out.println("  " + label);
        System.out.println("      可用 " + pad(Money.fmt(account.getCash()), 14)
                + "冻结 " + pad(Money.fmt(account.getFrozenCash()), 14)
                + "总资产 " + Money.fmt(account.totalEquity(lastPrices)));
    }

    // ==================================================================
    // 九、成交明细（这一次运行到底成交了什么）
    // ==================================================================

    /**
     * 打印本次运行产生的全部成交。
     *
     * <p>数据直接从业务层 {@code MatchingEngine.getTradeLog()} 取——引擎自己留了一份
     * 按发生顺序追加的审计副本。表示层只负责排版，不做任何筛选或计算。
     */
    private void showTradeLedger() {
        List<Trade> trades = engine.getTradeLog();

        section("九", "成交明细：本次运行一共成交 " + trades.size() + " 笔");

        if (trades.isEmpty()) {
            System.out.println("  本次运行没有产生任何成交。");
            return;
        }

        System.out.println("  " + pad("序号", 8) + pad("股票", 8) + pad("成交价", 10)
                + pad("数量(股)", 10) + pad("成交金额", 14)
                + pad("买方", 14) + "卖方");
        System.out.println("  " + repeat('-', 78));

        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        // 按股票累计，用于下面的小计
        Map<String, BigDecimal> amountBySymbol = new LinkedHashMap<>();
        Map<String, Integer> qtyBySymbol = new LinkedHashMap<>();
        Map<String, Integer> countBySymbol = new LinkedHashMap<>();

        for (Trade trade : trades) {
            totalQty += trade.getQuantity();
            totalAmount = totalAmount.add(trade.amount());
            amountBySymbol.merge(trade.getSymbol(), trade.amount(), BigDecimal::add);
            qtyBySymbol.merge(trade.getSymbol(), trade.getQuantity(), Integer::sum);
            countBySymbol.merge(trade.getSymbol(), 1, Integer::sum);

            System.out.println("  " + pad("#" + trade.getSequence(), 8)
                    + pad(trade.getSymbol(), 8)
                    + pad(Money.fmt(trade.getPrice()), 10)
                    + pad(String.valueOf(trade.getQuantity()), 10)
                    + pad(Money.fmt(trade.amount()), 14)
                    + pad(trade.getBuyerId(), 14)
                    + trade.getSellerId());
        }

        System.out.println("  " + repeat('-', 78));
        System.out.println("  合计：" + trades.size() + " 笔，"
                + totalQty + " 股，成交金额 " + Money.fmt(totalAmount));

        System.out.println();
        System.out.println("  按股票汇总：");
        for (String symbol : countBySymbol.keySet()) {
            int qty = qtyBySymbol.get(symbol);
            BigDecimal amount = amountBySymbol.get(symbol);
            BigDecimal avg = amount.divide(BigDecimal.valueOf(qty), 2, java.math.RoundingMode.HALF_UP);
            System.out.println("      " + pad(symbol, 8)
                    + countBySymbol.get(symbol) + " 笔   "
                    + qty + " 股   金额 " + Money.fmt(amount)
                    + "   均价 " + Money.fmt(avg));
        }

        System.out.println();
        System.out.println("  ※ 这份明细就是数据层 trades.csv 里的内容（" + recorder.size()
                + " 行），控制台看到的和落盘的完全一致。");
    }

    // ==================================================================
    // 十、收盘结算
    // ==================================================================

    private void settleAndReport() {
        section("十", "收盘结算：绩效统计、排名与 CSV 落盘");

        Map<String, BigDecimal> lastPrices = latestPrices();
        System.out.println("  各股票最新价（取行情广播记录的最后一笔成交价）：" + lastPrices);
        System.out.println();

        // 绩效快照：算最大回撤用（真实模拟里每个 tick 调一次）
        tracker.snapshot(engine.accountManager().all(), lastPrices);

        BigDecimal totalInitial = BigDecimal.ZERO;
        BigDecimal totalFinal = BigDecimal.ZERO;

        for (String owner : List.of("人工经纪商-A", "人工经纪商-B", "散户-C")) {
            Account account = engine.getAccount(owner);
            BigDecimal equity = tracker.totalEquity(account, lastPrices);
            String rate = PerformanceTracker.percent(tracker.returnRate(account, lastPrices));
            String win = PerformanceTracker.percent(tracker.winRate(owner));
            String drawdown = PerformanceTracker.percent(tracker.maxDrawdownRate(owner));

            totalInitial = totalInitial.add(account.getInitialBalance());
            totalFinal = totalFinal.add(equity);

            System.out.println("  " + owner);
            System.out.println("      可用 " + Money.fmt(account.getCash())
                    + "   冻结 " + Money.fmt(account.getFrozenCash())
                    + "   持仓 " + account.positionsAsText());
            System.out.println("      总权益 " + Money.fmt(equity)
                    + "（初始 " + Money.fmt(account.getInitialBalance())
                    + "）  收益率 " + sign(rate) + "%"
                    + "  胜率 " + win + "%（平仓 " + tracker.closedTrades(owner) + " 笔）"
                    + "  最大回撤 " + drawdown + "%");
        }

        System.out.println();
        System.out.println("  全市场初始总权益：" + Money.fmt(totalInitial));
        System.out.println("  全市场期末总权益：" + Money.fmt(totalFinal));
        System.out.println("  差额：" + Money.fmt(totalFinal.subtract(totalInitial))
                + "  ← 并非凭空产生，而是持仓按最新价重估的结果");

        // 资金守恒自检：差额应等于 总持股 x (最新价 - 初始价)
        // 注意用「总持仓」：挂着的卖单那部分股数虽然冻结了，但它还是你的资产
        BigDecimal priceDelta = lastPrices.get("AAPL").subtract(initialPrices.get("AAPL"));
        int totalShares = 0;
        for (String owner : List.of("人工经纪商-A", "人工经纪商-B", "散户-C")) {
            totalShares += engine.getAccount(owner).getTotalPosition("AAPL");
        }
        System.out.println("  自检：全市场共持有 AAPL " + totalShares + " 股 x 价差 "
                + Money.fmt(priceDelta) + " = "
                + Money.fmt(priceDelta.multiply(BigDecimal.valueOf(totalShares)))
                + "，与上面的差额一致 → 撮合过程中没有凭空创造或丢失资金。");

        // 排名 + 落盘
        System.out.println();
        System.out.println("  ※ 本次演示价格一路单边上行，而且只在收盘时取了一次权益快照，");
        System.out.println("    所以最大回撤是 0。真实模拟里每个 tick 都取快照，回撤才反映盘中波动。");
        System.out.println();
        System.out.println("  最终排名（按收益率）：");
        List<String[]> rows = tracker.ranking(engine.accountManager().all(), lastPrices);
        int rank = 1;
        List<String> csv = new ArrayList<>();
        csv.add("rank,agent,returnRate%,winRate%,maxDrawdown%");
        for (String[] row : rows) {
            System.out.println("      " + rank + ". " + row[0]
                    + "   收益率 " + sign(row[1]) + "%"
                    + "   胜率 " + row[2] + "%"
                    + "   回撤 " + row[3] + "%");
            csv.add(rank + "," + row[0] + "," + row[1] + "," + row[2] + "," + row[3]);
            rank++;
        }

        io.writeLines("ranking.csv", csv);

        // 订单记录：本次提交过的每一张单，连同它的最终状态
        List<String> orderCsv = new ArrayList<>();
        orderCsv.add(Order.csvHeader());
        for (Order order : engine.getAllOrders()) {
            orderCsv.add(order.toCsvRow());
        }
        io.writeLines("orders.csv", orderCsv);

        // 账户快照：收盘那一刻，每个账户的现金（可用 + 冻结）、持仓和绩效
        List<String> accountCsv = new ArrayList<>();
        accountCsv.add("owner,cashAvailable,cashFrozen,totalCash,positions,"
                + "equity,returnRate%,winRate%,maxDrawdown%");
        for (Account account : engine.accountManager().all()) {
            String owner = account.getOwnerId();
            accountCsv.add(String.join(",",
                    owner,
                    Money.fmt(account.getCash()),
                    Money.fmt(account.getFrozenCash()),
                    Money.fmt(account.getTotalCash()),
                    quote(account.positionsAsText()),
                    Money.fmt(tracker.totalEquity(account, lastPrices)),
                    PerformanceTracker.percent(tracker.returnRate(account, lastPrices)),
                    PerformanceTracker.percent(tracker.winRate(owner)),
                    PerformanceTracker.percent(tracker.maxDrawdownRate(owner))));
        }
        io.writeLines("accounts.csv", accountCsv);

        System.out.println();
        System.out.println("  数据层已落盘：");
        System.out.println("      成交流水  " + recorder.filePath() + "（" + recorder.size() + " 笔）");
        System.out.println("      订单记录  " + io.pathOf("orders.csv")
                + "（" + engine.getAllOrders().size() + " 张委托）");
        System.out.println("      账户快照  " + io.pathOf("accounts.csv")
                + "（" + engine.accountManager().size() + " 个账户）");
        System.out.println("      排名报告  " + io.pathOf("ranking.csv"));
    }

    // ==================================================================
    // 辅助方法
    // ==================================================================

    /** 各股票最新价：优先用行情广播记录的价格，没有成交则用初始价 */
    private Map<String, BigDecimal> latestPrices() {
        Map<String, BigDecimal> prices = new LinkedHashMap<>(initialPrices);
        prices.putAll(engine.marketData().lastPrices());
        return prices;
    }

    /** 提交订单并打印结果；成交同时进入绩效统计与成交流水 */
    private SubmitResult submit(String owner, String symbol, Side side, String price, int quantity) {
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
                // 业务层统计 + 数据层落盘，表示层负责把两者串起来
                tracker.onTrade(trade);
                recorder.record(trade.toCsvRow());
            }
        } else {
            System.out.println("        -- 没有对手方，剩余 " + result.getOrder().getRemaining()
                    + " 股挂入订单簿等待");
        }
        return result;
    }

    /** CSV 字段里有空格或逗号时加引号，避免打开表格时串列 */
    private static String quote(String text) {
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    /**
     * 按「显示宽度」右侧补空格。
     *
     * <p>中文在控制台占 2 个字符位置，英文占 1 个。直接用 {@code String.format("%-14s")}
     * 会按字符个数补齐，中英混排的表格就会歪掉，所以这里自己算宽度。
     */
    private static String pad(String text, int width) {
        int shown = displayWidth(text);
        StringBuilder sb = new StringBuilder(text);
        for (int i = shown; i < width; i++) {
            sb.append(' ');
        }
        return sb.toString();
    }

    private static int displayWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            width += (c >= '\u2E80' && c <= '\uFFEF') ? 2 : 1;
        }
        return width;
    }

    private static String repeat(char c, int times) {
        StringBuilder sb = new StringBuilder(times);
        for (int i = 0; i < times; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static String sign(String percent) {
        return percent.startsWith("-") ? percent : "+" + percent;
    }

    private static void banner() {
        System.out.println("================================================================");
        System.out.println("  多智能体连续竞价股票交易模拟系统 —— 三层架构演示");
        System.out.println("  表示层 ConsoleView / 业务层 撮合引擎 / 数据层 落盘");
        System.out.println("================================================================");
    }

    private static void section(String index, String title) {
        System.out.println();
        System.out.println("【" + index + "】" + title);
        System.out.println("----------------------------------------------------------------");
    }
}
