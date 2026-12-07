package com.stockmarket.presentation.gui;

import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.OrderStatus;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.business.model.Trade;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.function.Function;

/**
 * 下单回执：把「这一张单到底吃了几笔」摊开给人看。
 *
 * <p>一张买单价高于好几档卖价时，撮合会一笔一笔吃上去，
 * 界面上看到的是好几行成交，但很难分辨哪些属于同一张单。
 * 这个对话框就是回答那个问题：这张单成交了几笔、每笔多少股、什么价、对手是谁、
 * 加权均价多少、还剩多少没成交。
 *
 * <p>它只读 {@link SubmitResult}，不碰业务层——数据在提交订单那一刻就已经算好了。
 */
final class OrderReceiptDialog {

    private OrderReceiptDialog() {
    }

    static void show(Window owner, SubmitResult result) {
        // 必须推迟到下一帧再弹：调用方往往正处在按钮回调或动画回调里，
        // 那种时刻 JavaFX 不允许开启嵌套事件循环（showAndWait 会直接抛异常）。
        javafx.application.Platform.runLater(() -> doShow(owner, result));
    }

    private static void doShow(Window owner, SubmitResult result) {
        Order order = result.getOrder();
        List<Trade> trades = result.getTrades();

        Dialog<Void> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("下单回执");
        dialog.setHeaderText(headline(order, trades));
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.getDialogPane().setContent(body(order, trades));
        dialog.getDialogPane().setPrefWidth(560);
        dialog.showAndWait();
    }

    // ------------------------------------------------------------------
    // 头部一句话说清结果
    // ------------------------------------------------------------------

    private static String headline(Order order, List<Trade> trades) {
        String side = order.getSide() == Side.BUY ? "买入" : "卖出";
        String base = "订单 #" + order.getId() + " · " + side + " " + order.getSymbol()
                + " " + order.getQuantity() + " 股 @ " + order.getPrice().toPlainString();

        if (trades.isEmpty()) {
            return base + "\n一股没成交，已挂在" + (order.getSide() == Side.BUY ? "买盘" : "卖盘")
                    + "排队等对手方";
        }
        if (order.getStatus() == OrderStatus.FILLED) {
            return base + "\n成交 " + trades.size() + " 笔，全部成交";
        }
        return base + "\n成交 " + trades.size() + " 笔，共 " + sumQuantity(trades)
                + " 股，剩余 " + order.getRemaining() + " 股还挂在盘口";
    }

    // ------------------------------------------------------------------
    // 主体：逐笔表 + 汇总
    // ------------------------------------------------------------------

    private static VBox body(Order order, List<Trade> trades) {
        VBox box = new VBox(12);
        box.setPadding(new Insets(10, 4, 4, 4));

        if (trades.isEmpty()) {
            Label hint = new Label("没有成交不代表单没进去：它已经冻结了资金，"
                    + "挂在订单簿里等价格对上。可以在「未完成委托」里撤掉它。");
            hint.setWrapText(true);
            hint.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #6b7280;");
            box.getChildren().add(hint);
        } else {
            box.getChildren().add(buildTradeTable(order, trades));
        }
        box.getChildren().add(buildSummary(order, trades));
        return box;
    }

    private static TableView<Trade> buildTradeTable(Order order, List<Trade> trades) {
        TableView<Trade> table = new TableView<>(FXCollections.observableArrayList(trades));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setStyle("-fx-font-size: 12.5px;");
        table.getColumns().add(column("成交价", 110, t -> Widgets.money(t.getPrice())));
        table.getColumns().add(column("数量", 80, t -> t.getQuantity() + " 股"));
        table.getColumns().add(column("金额", 130, t -> Widgets.money(t.amount())));
        table.getColumns().add(column("对手方", 170,
                t -> order.getSide() == Side.BUY ? t.getSellerId() : t.getBuyerId()));

        int rows = Math.min(trades.size(), 6);
        table.setPrefHeight(30 + rows * 26);
        table.setMinHeight(30 + rows * 26);
        return table;
    }

    private static GridPane buildSummary(Order order, List<Trade> trades) {
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(72);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(c0, c1);

        int filled = sumQuantity(trades);
        BigDecimal amount = totalAmount(trades);

        int row = 0;
        grid.add(kv("成交笔数", trades.size() + " 笔"), 0, row++, 2, 1);
        grid.add(kv("成交数量", filled + " / " + order.getQuantity() + " 股"), 0, row++, 2, 1);
        grid.add(kv("成交金额", Widgets.money(amount)), 0, row++, 2, 1);
        grid.add(kv("加权均价", filled == 0 ? "—" : Widgets.money(averagePrice(trades))), 0, row++, 2, 1);
        grid.add(kv("剩余未成交", order.getRemaining() + " 股"), 0, row++, 2, 1);

        String status = switch (order.getStatus()) {
            case FILLED -> "全部成交";
            case PARTIALLY_FILLED -> "部分成交";
            case CANCELLED -> "已撤销";
            default -> "挂单等待";
        };
        HBox statusRow = new HBox(8, statusKey(),
                Widgets.text(status, 12.5, Widgets.TEXT, true));
        statusRow.setAlignment(Pos.CENTER_LEFT);
        grid.add(statusRow, 0, row, 2, 1);
        return grid;
    }

    private static Label statusKey() {
        Label label = Widgets.text("订单状态", 12, Widgets.MUTED, false);
        label.setMinWidth(72);
        return label;
    }

    private static HBox kv(String key, String value) {
        Label k = Widgets.text(key, 12, Widgets.MUTED, false);
        k.setMinWidth(72);
        HBox row = new HBox(8, k, Widgets.text(value, 12.5, Widgets.TEXT, true));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static <T> TableColumn<T, String> column(String title, double width,
                                                     Function<T, String> getter) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cd -> new SimpleStringProperty(getter.apply(cd.getValue())));
        return column;
    }

    // ------------------------------------------------------------------
    // 小计算
    // ------------------------------------------------------------------

    private static int sumQuantity(List<Trade> trades) {
        return trades.stream().mapToInt(Trade::getQuantity).sum();
    }

    private static BigDecimal totalAmount(List<Trade> trades) {
        return trades.stream().map(Trade::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** 加权均价 = 总金额 / 总股数；不是简单把几个成交价平均 */
    private static BigDecimal averagePrice(List<Trade> trades) {
        int quantity = sumQuantity(trades);
        if (quantity == 0) {
            return BigDecimal.ZERO;
        }
        return totalAmount(trades)
                .divide(BigDecimal.valueOf(quantity), 2, RoundingMode.HALF_UP);
    }
}
