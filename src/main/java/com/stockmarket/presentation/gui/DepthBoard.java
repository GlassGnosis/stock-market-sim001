package com.stockmarket.presentation.gui;

import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.DepthLevel;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.List;

/**
 * 盘口面板：卖五到买五，中间夹一行最新价。
 *
 * <p>布局是写死的十一行（卖5…卖1、最新价、买1…买5），
 * 每次刷新只改文字，不重建控件——界面每秒刷五次，重建会闪。
 */
class DepthBoard extends VBox {

    private static final int LEVELS = 5;

    private final Label symbolLabel = Widgets.text("", 15, Widgets.TEXT, true);
    private final Label lastLabel = Widgets.text("—", 26, Widgets.TEXT, true);
    private final Label changeLabel = Widgets.text("", 12, Widgets.MUTED, false);

    private final Label[] askPrice = new Label[LEVELS];
    private final Label[] askQty = new Label[LEVELS];
    private final Label[] bidPrice = new Label[LEVELS];
    private final Label[] bidQty = new Label[LEVELS];

    DepthBoard() {
        super(6);
        getChildren().addAll(buildHeader(), buildGrid());
        setPadding(new Insets(2));
    }

    private VBox buildHeader() {
        VBox box = new VBox(2, symbolLabel, Widgets.row(lastLabel, changeLabel));
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private GridPane buildGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(3);

        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(34);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setMinWidth(88);
        c1.setHgrow(Priority.ALWAYS);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setMinWidth(70);
        c2.setHalignment(HPos.RIGHT);
        grid.getColumnConstraints().addAll(c0, c1, c2);

        int row = 0;
        // 卖盘从高到低显示，卖一贴着中间的最新价
        for (int level = LEVELS; level >= 1; level--) {
            grid.addRow(row++, Widgets.caption("卖" + level), askPriceLabel(level - 1),
                    askQtyLabel(level - 1));
        }

        Label mid = Widgets.caption("最新");
        grid.add(mid, 0, row);
        Label gap = new Label("");
        grid.add(gap, 1, row);
        grid.add(new Label(""), 2, row);
        row++;

        for (int level = 1; level <= LEVELS; level++) {
            grid.addRow(row++, Widgets.caption("买" + level), bidPriceLabel(level - 1),
                    bidQtyLabel(level - 1));
        }

        return grid;
    }

    private Label askPriceLabel(int index) {
        askPrice[index] = numberLabel(Widgets.DOWN);
        return askPrice[index];
    }

    private Label askQtyLabel(int index) {
        askQty[index] = numberLabel(Widgets.MUTED);
        return askQty[index];
    }

    private Label bidPriceLabel(int index) {
        bidPrice[index] = numberLabel(Widgets.UP);
        return bidPrice[index];
    }

    private Label bidQtyLabel(int index) {
        bidQty[index] = numberLabel(Widgets.MUTED);
        return bidQty[index];
    }

    private Label numberLabel(String color) {
        Label label = Widgets.text("", 13, color, false);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setAlignment(Pos.CENTER_RIGHT);
        return label;
    }

    /**
     * 用一份快照刷新。
     *
     * @param snapshot 盘口快照
     * @param openPrice 开盘价，用来算涨跌幅
     */
    void update(BookSnapshot snapshot, BigDecimal openPrice) {
        symbolLabel.setText(snapshot.symbol() + "  五档盘口");

        BigDecimal last = snapshot.lastPrice();
        lastLabel.setText(Widgets.money(last));

        if (last != null && openPrice != null) {
            BigDecimal delta = last.subtract(openPrice);
            double percent = openPrice.signum() == 0 ? 0
                    : delta.doubleValue() / openPrice.doubleValue() * 100;
            changeLabel.setText(Widgets.signed(delta) + "  (" + String.format("%+.2f%%", percent) + ")");
            changeLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + Widgets.colorOf(delta) + ";"
                    + "-fx-font-family: '" + Widgets.FONT + "';");
            lastLabel.setStyle("-fx-font-size: 26px; -fx-font-weight: bold; -fx-text-fill: "
                    + Widgets.colorOf(delta) + "; -fx-font-family: '" + Widgets.FONT + "';");
        } else {
            changeLabel.setText("");
        }

        fill(askPrice, askQty, snapshot.asks());
        fill(bidPrice, bidQty, snapshot.bids());
    }

    private void fill(Label[] priceLabels, Label[] qtyLabels, List<DepthLevel> levels) {
        for (int i = 0; i < LEVELS; i++) {
            if (i < levels.size()) {
                DepthLevel level = levels.get(i);
                priceLabels[i].setText(Widgets.money(level.price()));
                qtyLabels[i].setText(level.quantity() + " 股");
            } else {
                // 空档位留白，不要一排「—」，看着像出错了
                priceLabels[i].setText("");
                qtyLabels[i].setText("");
            }
        }
    }
}
