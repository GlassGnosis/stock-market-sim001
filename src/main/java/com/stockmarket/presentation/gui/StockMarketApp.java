package com.stockmarket.presentation.gui;

import com.stockmarket.agent.AgentRunner;
import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.PerformanceTracker;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.Trade;
import com.stockmarket.data.Config;
import com.stockmarket.presentation.SimulationSetup;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 图形界面主窗口。
 *
 * <p>界面只做三件事：把业务层的数据取出来、画在表格里、把按钮的点击翻译成业务调用。
 * 它不知道订单簿是 TreeMap，也不知道成交怎么撮合——这些都在业务层。
 *
 * <p>刷新靠一条 {@link Timeline}，每 250 毫秒跑一次 {@link #refresh()}。
 * 智能体在后台线程下单，所以每次刷新取的都是「那一刻的快照」。
 */
public class StockMarketApp extends Application {

    private static final int REFRESH_MILLIS = 250;

    private SimulationSetup setup;
    private MatchingEngine engine;
    private AgentRunner runner;
    private PerformanceTracker tracker;

    private String currentSymbol;
    private long lastTradeSequence = 0;

    /**
     * 我自己在对话框里下过的单号。
     *
     * <p>成交记录里本来就带买卖双方的订单号（{@code Trade.getBuyOrderId()}），
     * 所以「这笔成交是不是我这单吃出来的」不需要业务层额外配合，
     * 界面记住自己下过的单号，比对一下就行。
     */
    private final java.util.Set<Long> myOrderIds = new java.util.LinkedHashSet<>();

    private Stage stage;
    private TabPane tabs;

    private final DepthBoard depthBoard = new DepthBoard();
    private final TableView<Trade> tradeTable = new TableView<>();
    private final TableView<MyOrderRow> myOrderTable = new TableView<>();
    private final TableView<Order> orderTable = new TableView<>();
    private final TableView<AccountRow> accountTable = new TableView<>();
    private final TableView<String[]> rankTable = new TableView<>();
    private final TableView<AgentRunner.AgentStatus> agentTable = new TableView<>();
    private final ListView<String> logView = new ListView<>();

    private final VBox stockList = new VBox(4);
    private final Map<String, Label> stockPrices = new HashMap<>();
    private final Map<String, HBox> stockRows = new HashMap<>();

    private final Label stateLabel = Widgets.text("未开始", 12, Widgets.MUTED, false);
    private final Label clockLabel = Widgets.text("00:00", 12, Widgets.TEXT, true);
    private final Label tradeCountLabel = Widgets.text("成交 0 笔", 12, Widgets.TEXT, false);

    private final Button startButton = primaryButton("开始");
    private final Button stepButton = plainButton("单步");
    private final Button buyButton = plainButton("下单");
    private final Button cancelButton = plainButton("撤单");

    private Timeline timeline;
    private long startedAt;

    /** 账户表格的一行 */
    private record AccountRow(String owner, String cash, String frozen,
                              String positions, String equity, String rate) {
    }

    /**
     * 「我的委托」表格的一行：一张手动单的成交总结。
     *
     * <p>{@code average} 是这张单所有成交的加权均价（总金额 ÷ 总股数），
     * 和 {@code price}（委托价）不是一回事——吃了几档才会有差别。
     */
    private record MyOrderRow(String id, String side, String price, String quantity,
                              String deals, String filled, String average,
                              String remaining, String status) {
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        setup = new SimulationSetup(2000);
        engine = setup.engine;
        runner = setup.runner;
        currentSymbol = setup.mainSymbol;

        tracker = new PerformanceTracker();
        registerOpeningPositions();

        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: " + Widgets.BG + ";");
        root.setTop(buildToolbar());
        root.setCenter(buildBody());
        root.setBottom(buildFooter());

        Scene scene = new Scene(root, 1420, 880);
        scene.setFill(javafx.scene.paint.Color.web(Widgets.BG));

        stage.setTitle("多智能体股票交易模拟系统 · 实时行情");
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> shutdown());
        stage.show();

        selectSymbol(currentSymbol);
        refresh();
        startClock();

        // 截图模式：自动跑一会儿、存一张图、退出。用来在没有人工操作时验证界面渲染。
        if (getParameters().getRaw().contains("--snapshot")) {
            runner.start();
            startButton.setText("暂停");
            javafx.animation.PauseTransition pause =
                    new javafx.animation.PauseTransition(Duration.seconds(7));
            pause.setOnFinished(e -> {
                saveSnapshot(scene);
                shutdown();
                Platform.exit();
            });
            pause.play();
        }

        // 关窗口时把智能体线程收掉，否则点关闭后进程还挂着
        Platform.runLater(() -> stage.getScene().getWindow().setOnHidden(e -> shutdown()));
    }

    /** 把当前窗口存成 PNG */
    private void saveSnapshot(Scene scene) {
        try {
            javafx.scene.image.WritableImage image = scene.snapshot(null);
            java.io.File out = new java.io.File("target/gui-main.png");
            javax.imageio.ImageIO.write(
                    javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png", out);
            System.out.println("界面截图：" + out.getAbsolutePath());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ==================================================================
    // 布局
    // ==================================================================

    private HBox buildToolbar() {
        Label title = Widgets.text("多智能体股票交易模拟", 17, Widgets.TEXT, true);
        Label subtitle = Widgets.text("连续竞价 · 价格优先 / 时间优先", 11.5, Widgets.MUTED, false);

        startButton.setOnAction(e -> toggleRun());
        stepButton.setOnAction(e -> {
            runner.stepAll();
            refresh();
        });
        buyButton.setOnAction(e -> openOrderDialog());
        cancelButton.setOnAction(e -> cancelSelected());

        ComboBox<String> speed = new ComboBox<>(
                FXCollections.observableArrayList("慢速", "正常", "快速"));
        speed.setValue("正常");
        speed.setOnAction(e -> {
            long interval = switch (speed.getValue()) {
                case "慢速" -> 4000;
                case "快速" -> 800;
                default -> 2000;
            };
            runner.setIntervalMillis(interval);
        });

        HBox bar = new HBox(12, new VBox(1, title, subtitle), Widgets.spring(),
                stateLabel, clockLabel, tradeCountLabel,
                separator(), startButton, stepButton,
                separator(), new Label("智能体节奏"), speed,
                separator(), buyButton, cancelButton);
        bar.setPadding(new Insets(12, 18, 12, 18));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setStyle("-fx-background-color: white; -fx-border-color: transparent transparent "
                + Widgets.BORDER + " transparent;");
        return bar;
    }

    private HBox buildBody() {
        VBox left = buildStockColumn();
        VBox middle = buildMiddleColumn();
        VBox right = buildRightColumn();

        HBox.setHgrow(middle, Priority.ALWAYS);
        HBox body = new HBox(12, left, middle, right);
        body.setPadding(new Insets(12, 14, 6, 14));
        VBox.setVgrow(body, Priority.ALWAYS);
        return body;
    }

    private VBox buildStockColumn() {
        VBox card = Widgets.card("股票池", stockList);
        card.setPrefWidth(196);
        card.setMinWidth(196);

        for (String symbol : engine.getSymbols()) {
            Label code = Widgets.text(symbol, 13, Widgets.TEXT, true);
            Label price = Widgets.text("—", 13, Widgets.MUTED, false);
            HBox row = new HBox(8, code, Widgets.spring(), price);
            row.setPadding(new Insets(8, 8, 8, 8));
            row.setStyle("-fx-background-radius: 8;");
            row.setOnMouseClicked(e -> selectSymbol(symbol));

            stockPrices.put(symbol, price);
            stockRows.put(symbol, row);
            stockList.getChildren().add(row);
        }

        VBox column = new VBox(card);
        VBox.setVgrow(card, Priority.ALWAYS);
        return column;
    }

    private VBox buildMiddleColumn() {
        VBox depthCard = Widgets.card("盘口", depthBoard);
        depthCard.setPrefHeight(296);

        tradeTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        tradeTable.setStyle("-fx-font-size: 12.5px;");
        tradeTable.getColumns().addAll(List.of(
                col("价格", 82, t -> Widgets.money(t.getPrice())),
                col("数量", 62, t -> t.getQuantity() + " 股"),
                col("我的单", 68, this::myOrderTagOf),
                col("买方", 104, Trade::getBuyerId),
                col("卖方", 104, Trade::getSellerId),
                col("股票", 58, Trade::getSymbol)));

        // 自己下的单吃出来的成交，整行铺一层淡黄底：
        // 几十行流水里，"我这一单吃了哪几笔"要能一眼挑出来。
        tradeTable.setRowFactory(view -> new javafx.scene.control.TableRow<>() {
            @Override
            protected void updateItem(Trade item, boolean empty) {
                super.updateItem(item, empty);
                setStyle(item != null && isMyTrade(item)
                        ? "-fx-background-color: #fff7e6;" : "");
            }
        });

        buildOrderTable();
        buildMyOrderTable();
        logView.setStyle("-fx-font-size: 11.5px; -fx-background-color: transparent;");

        tabs = new TabPane();
        Tab tapeTab = new Tab("成交明细", tradeTable);
        tapeTab.setClosable(false);
        Tab mineTab = new Tab("我的委托", myOrderTable);
        mineTab.setClosable(false);
        Tab orderTab = new Tab("未完成委托", orderTable);
        orderTab.setClosable(false);
        Tab logTab = new Tab("智能体日志", logView);
        logTab.setClosable(false);
        tabs.getTabs().addAll(tapeTab, mineTab, orderTab, logTab);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        VBox column = new VBox(10, depthCard, Widgets.card("交易流水", tabs));
        VBox.setVgrow(column.getChildren().get(1), Priority.ALWAYS);
        return column;
    }

    private void buildOrderTable() {
        orderTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        orderTable.setStyle("-fx-font-size: 12.5px;");
        orderTable.getColumns().addAll(List.of(
                col("编号", 60, o -> "#" + o.getId()),
                col("账户", 120, Order::getOwnerId),
                col("方向", 60, o -> o.getSide() == Side.BUY ? "买入" : "卖出"),
                col("价格", 90, o -> Widgets.money(o.getPrice())),
                col("剩余", 70, o -> o.getRemaining() + " 股"),
                col("股票", 80, Order::getSymbol)));
    }

    /**
     * 「我的委托」：每张手动单一行，把这张单的成交情况汇总在一行里。
     *
     * <p>和「成交明细」正好是两个视角：那边是一笔一笔的流水，
     * 这边是「我这一单最后打成什么样」——成交几笔、均价多少、还剩多少。
     */
    private void buildMyOrderTable() {
        myOrderTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        myOrderTable.setStyle("-fx-font-size: 12.5px;");
        myOrderTable.getColumns().addAll(List.of(
                col("单号", 56, MyOrderRow::id),
                col("方向", 46, MyOrderRow::side),
                col("委托价", 78, MyOrderRow::price),
                col("数量", 54, MyOrderRow::quantity),
                col("笔数", 48, MyOrderRow::deals),
                col("已成交", 62, MyOrderRow::filled),
                col("成交均价", 82, MyOrderRow::average),
                col("剩余", 56, MyOrderRow::remaining),
                col("状态", 72, MyOrderRow::status)));
        myOrderTable.setPlaceholder(Widgets.caption("还没有手动下单。点顶部的「下单」下一张试试。"));
    }

    private VBox buildRightColumn() {
        accountTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        accountTable.setStyle("-fx-font-size: 11.5px;");
        accountTable.getColumns().addAll(List.of(
                col("账户", 84, AccountRow::owner),
                col("可用", 74, AccountRow::cash),
                col("冻结", 62, AccountRow::frozen),
                col("持仓", 140, AccountRow::positions),
                col("权益", 74, AccountRow::equity),
                col("收益率", 52, AccountRow::rate)));

        rankTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        rankTable.setStyle("-fx-font-size: 11.5px;");
        rankTable.getColumns().addAll(List.of(
                col("账户", 120, r -> r[0]),
                col("收益率%", 80, r -> r[1]),
                col("胜率%", 70, r -> r[2]),
                col("回撤%", 70, r -> r[3])));

        agentTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        agentTable.setStyle("-fx-font-size: 11.5px;");
        agentTable.getColumns().addAll(List.of(
                col("智能体", 92, AgentRunner.AgentStatus::id),
                col("策略", 78, AgentRunner.AgentStatus::strategy),
                col("最近一次想法", 300, AgentRunner.AgentStatus::thought)));

        logView.setStyle("-fx-font-size: 11.5px; -fx-background-color: transparent;");

        VBox column = new VBox(10,
                Widgets.card("账户", accountTable),
                Widgets.card("排名", rankTable),
                Widgets.card("智能体", agentTable));
        column.setPrefWidth(500);
        column.setMinWidth(500);

        // 六七个账户要一次看全，表格高度按行数给足，别让它自己缩
        accountTable.setPrefHeight(206);
        accountTable.setMinHeight(206);
        rankTable.setPrefHeight(206);
        rankTable.setMinHeight(206);

        VBox.setVgrow(column.getChildren().get(0), Priority.NEVER);
        VBox.setVgrow(column.getChildren().get(1), Priority.NEVER);
        VBox.setVgrow(column.getChildren().get(2), Priority.ALWAYS);
        return column;
    }

    private HBox buildFooter() {
        Label hint = Widgets.caption(
                "提示：智能体在后台线程下单，界面每 250 毫秒取一次快照；下单、撤单都走同一把锁。");
        HBox bar = new HBox(hint);
        bar.setPadding(new Insets(6, 18, 10, 18));
        return bar;
    }

    // ==================================================================
    // 刷新
    // ==================================================================

    private void startClock() {
        startedAt = System.currentTimeMillis();
        timeline = new Timeline(new KeyFrame(Duration.millis(REFRESH_MILLIS), e -> refresh()));
        timeline.setCycleCount(Animation.INDEFINITE);
        timeline.play();
    }

    private void refresh() {
        try {
            // 1. 把新成交喂给绩效统计，回撤和胜率才不会漏算
            for (Trade trade : engine.recentTrades(200)) {
                if (trade.getSequence() > lastTradeSequence) {
                    tracker.onTrade(trade);
                    lastTradeSequence = trade.getSequence();
                }
            }

            // 没成交过的股票没有「最新价」，估值时用开盘价兜底。
            // 不兜底的话，持有 GOOGL 的账户权益会凭空少一截，收益率算成 -51%。
            Map<String, BigDecimal> lastPrices = new java.util.HashMap<>(engine.lastPrices());
            for (String symbol : engine.getSymbols()) {
                lastPrices.putIfAbsent(symbol, Config.initialPrice(symbol));
            }
            tracker.snapshot(engine.accountManager().all(), lastPrices);

            // 2. 盘口
            BookSnapshot snapshot = engine.snapshot(currentSymbol, 5);
            depthBoard.update(snapshot, Config.initialPrice(currentSymbol));

            // 3. 股票列表
            refreshStockList(lastPrices);

            // 4. 成交与委托
            List<Trade> recent = new ArrayList<>(engine.recentTrades(30));
            java.util.Collections.reverse(recent);
            tradeTable.setItems(FXCollections.observableArrayList(recent));
            orderTable.setItems(FXCollections.observableArrayList(engine.getLiveOrders()));
            refreshMyOrders();

            // 5. 账户与排名
            refreshAccounts(lastPrices);

            // 6. 智能体
            agentTable.setItems(FXCollections.observableArrayList(runner.statuses()));

            // 7. 日志
            List<String> logs = new ArrayList<>();
            for (AgentRunner.LogEntry entry : runner.recentLogs(60)) {
                logs.add((entry.success() ? "· " : "× ") + entry.time() + "  "
                        + entry.agentId() + "  " + entry.text());
            }
            logView.setItems(FXCollections.observableArrayList(logs));

            // 8. 顶部状态
            long seconds = (System.currentTimeMillis() - startedAt) / 1000;
            clockLabel.setText(String.format("%02d:%02d", seconds / 60, seconds % 60));
            tradeCountLabel.setText("成交 " + engine.getTradeCount() + " 笔");
            stateLabel.setText(runner.isRunning()
                    ? (runner.isPaused() ? "已暂停" : "运行中")
                    : "未开始");
            stateLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: "
                    + (runner.isRunning() && !runner.isPaused() ? Widgets.UP : Widgets.MUTED) + ";"
                    + "-fx-font-family: '" + Widgets.FONT + "';");
        } catch (RuntimeException e) {
            // 刷新期间业务层刚好在改结构，跳过这一帧就行，不能让界面崩掉
            System.err.println("刷新跳过一帧：" + e);
        }
    }

    private void refreshStockList(Map<String, BigDecimal> lastPrices) {
        for (String symbol : engine.getSymbols()) {
            BigDecimal last = lastPrices.get(symbol);
            BigDecimal open = Config.initialPrice(symbol);
            Label price = stockPrices.get(symbol);
            if (last == null) {
                price.setText(Widgets.money(open));
                price.setStyle("-fx-font-size: 13px; -fx-text-fill: " + Widgets.MUTED + ";");
            } else {
                BigDecimal delta = last.subtract(open);
                price.setText(Widgets.money(last));
                price.setStyle("-fx-font-size: 13px; -fx-text-fill: " + Widgets.colorOf(delta) + ";");
            }
        }
    }

    private void refreshAccounts(Map<String, BigDecimal> lastPrices) {
        List<AccountRow> rows = new ArrayList<>();
        for (Account account : engine.accountManager().all()) {
            rows.add(new AccountRow(
                    account.getOwnerId(),
                    Widgets.money(account.getCash()),
                    Widgets.money(account.getFrozenCash()),
                    formatPositions(account),
                    Widgets.money(tracker.totalEquity(account, lastPrices)),
                    PerformanceTracker.percent(tracker.returnRate(account, lastPrices)) + "%"));
        }
        accountTable.setItems(FXCollections.observableArrayList(rows));

        List<String[]> ranks = new ArrayList<>();
        int index = 1;
        for (String[] row : tracker.ranking(engine.accountManager().all(), lastPrices)) {
            ranks.add(new String[]{index++ + ". " + row[0], row[1], row[2], row[3]});
        }
        rankTable.setItems(FXCollections.observableArrayList(ranks));
    }

    /** 持仓列只写「代码 + 股数」，完整描述（含冻结股数）太长，表格放不下 */
    private String formatPositions(Account account) {
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (String symbol : engine.getSymbols()) {
            int quantity = account.getTotalPosition(symbol);
            if (quantity <= 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("  ");
            }
            sb.append(symbol).append(' ').append(quantity);
            if (++shown >= 2) {
                sb.append(" …");
                break;
            }
        }
        return sb.length() == 0 ? "—" : sb.toString();
    }

    // ==================================================================
    // 交互
    // ==================================================================

    private void toggleRun() {
        if (!runner.isRunning()) {
            runner.start();
            startButton.setText("暂停");
        } else {
            runner.setPaused(!runner.isPaused());
            startButton.setText(runner.isPaused() ? "继续" : "暂停");
        }
        refresh();
    }

    private void selectSymbol(String symbol) {
        currentSymbol = symbol;
        for (Map.Entry<String, HBox> entry : stockRows.entrySet()) {
            boolean selected = entry.getKey().equals(symbol);
            entry.getValue().setStyle(selected
                    ? "-fx-background-color: " + Widgets.ACCENT_SOFT + "; -fx-background-radius: 8;"
                    : "-fx-background-radius: 8;");
        }
        refresh();
    }

    private void openOrderDialog() {
        if (engine == null) {
            return;
        }
        new OrderDialog(engine, currentSymbol).showAndWait().ifPresent(result -> {
            if (result == null) {
                return;
            }
            // 记住单号：之后每一笔成交都能靠它认回「这是我这单吃出来的」
            myOrderIds.add(result.getOrder().getId());
            refresh();
            logView.getItems().add(0, "· 订单 #" + result.getOrder().getId()
                    + " 产生 " + result.getTrades().size() + " 笔成交");
            OrderReceiptDialog.show(stage, result);
        });
    }

    // ------------------------------------------------------------------
    // 我的委托
    // ------------------------------------------------------------------

    /**
     * 重建「我的委托」表格。
     *
     * <p>成交流水里带着买卖双方的订单号，把属于我的那几笔挑出来按订单分组，
     * 就能算出每张单成交了几笔、均价多少。用 {@code recentTrades} 而不是
     * {@code getTradeLog}"：前者是快照，后者是内部列表的只读视图，
     * 后台线程正在成交时遍历会抛并发修改异常。
     */
    private void refreshMyOrders() {
        if (myOrderIds.isEmpty()) {
            myOrderTable.setItems(FXCollections.observableArrayList());
            return;
        }

        Map<Long, List<Trade>> tradesByOrder = new HashMap<>();
        for (Trade trade : engine.recentTrades(500)) {
            if (myOrderIds.contains(trade.getBuyOrderId())) {
                tradesByOrder.computeIfAbsent(trade.getBuyOrderId(), k -> new ArrayList<>()).add(trade);
            }
            if (myOrderIds.contains(trade.getSellOrderId())) {
                tradesByOrder.computeIfAbsent(trade.getSellOrderId(), k -> new ArrayList<>()).add(trade);
            }
        }

        List<MyOrderRow> rows = new ArrayList<>();
        for (Order order : engine.getAllOrders()) {
            if (!myOrderIds.contains(order.getId())) {
                continue;
            }
            List<Trade> deals = tradesByOrder.getOrDefault(order.getId(), List.of());
            int filled = deals.stream().mapToInt(Trade::getQuantity).sum();
            BigDecimal amount = deals.stream().map(Trade::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            String average = filled == 0 ? "—"
                    : Widgets.money(amount.divide(BigDecimal.valueOf(filled), 2,
                    java.math.RoundingMode.HALF_UP));

            rows.add(new MyOrderRow(
                    "#" + order.getId(),
                    order.getSide() == Side.BUY ? "买入" : "卖出",
                    Widgets.money(order.getPrice()),
                    String.valueOf(order.getQuantity()),
                    deals.size() + " 笔",
                    filled + " 股",
                    average,
                    order.getRemaining() + " 股",
                    statusText(order.getStatus())));
        }
        java.util.Collections.reverse(rows);
        myOrderTable.setItems(FXCollections.observableArrayList(rows));
    }

    /** 成交明细里「我的单」那一列：属于我的成交显示单号，否则留空 */
    private String myOrderTagOf(Trade trade) {
        if (myOrderIds.contains(trade.getBuyOrderId())) {
            return "#" + trade.getBuyOrderId();
        }
        if (myOrderIds.contains(trade.getSellOrderId())) {
            return "#" + trade.getSellOrderId();
        }
        return "";
    }

    private boolean isMyTrade(Trade trade) {
        return myOrderIds.contains(trade.getBuyOrderId())
                || myOrderIds.contains(trade.getSellOrderId());
    }

    private static String statusText(com.stockmarket.business.model.OrderStatus status) {
        return switch (status) {
            case FILLED -> "全部成交";
            case PARTIALLY_FILLED -> "部分成交";
            case CANCELLED -> "已撤销";
            default -> "挂单等待";
        };
    }

    private void cancelSelected() {
        Order selected = orderTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            logView.getItems().add(0, "× 先在「未完成委托」里选一张单");
            return;
        }
        try {
            engine.cancelOrder(selected.getId());
            refresh();
        } catch (RuntimeException e) {
            logView.getItems().add(0, "× 撤单失败：" + e.getMessage());
        }
    }

    private void registerOpeningPositions() {
        for (Account account : engine.accountManager().all()) {
            for (String symbol : engine.getSymbols()) {
                int quantity = account.getTotalPosition(symbol);
                if (quantity > 0) {
                    tracker.registerOpeningPosition(account.getOwnerId(), symbol, quantity,
                            Config.initialPrice(symbol));
                }
            }
        }
    }

    private void shutdown() {
        if (timeline != null) {
            timeline.stop();
        }
        if (setup != null) {
            setup.shutdown();
        }
    }

    // ==================================================================
    // 小工具
    // ==================================================================

    private static Button primaryButton(String text) {
        Button button = new Button(text);
        button.setStyle("-fx-background-color: " + Widgets.ACCENT + "; -fx-text-fill: white;"
                + "-fx-background-radius: 8; -fx-padding: 6 18 6 18; -fx-font-size: 12.5px;"
                + "-fx-cursor: hand;");
        return button;
    }

    private static Button plainButton(String text) {
        Button button = new Button(text);
        button.setStyle("-fx-background-color: white; -fx-text-fill: " + Widgets.TEXT + ";"
                + "-fx-border-color: " + Widgets.BORDER + "; -fx-border-radius: 8;"
                + "-fx-background-radius: 8; -fx-padding: 6 14 6 14; -fx-font-size: 12.5px;"
                + "-fx-cursor: hand;");
        return button;
    }

    private static Label separator() {
        Label label = new Label("|");
        label.setStyle("-fx-text-fill: " + Widgets.BORDER + ";");
        return label;
    }

    private static <T> TableColumn<T, String> col(String title, double width,
                                                  java.util.function.Function<T, String> getter) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                getter.apply(cd.getValue())));
        return column;
    }
}
