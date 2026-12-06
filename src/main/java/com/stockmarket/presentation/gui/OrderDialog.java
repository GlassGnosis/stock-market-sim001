package com.stockmarket.presentation.gui;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.data.Config;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 手动下单对话框。
 *
 * <p>它只是把「填表」翻译成一次 {@code submitOrder} 调用，
 * 校验、冻结、撮合全在业务层，界面这边不重复判断——否则两处规则迟早不一致。
 */
class OrderDialog {

    private final MatchingEngine engine;
    private final String defaultSymbol;

    OrderDialog(MatchingEngine engine, String defaultSymbol) {
        this.engine = engine;
        this.defaultSymbol = defaultSymbol;
    }

    Optional<String> showAndWait() {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("手动下单");
        dialog.setHeaderText("下单后立刻撮合，成交价取对手方挂单价");

        ButtonType okType = new ButtonType("提交", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);

        ComboBox<String> accountBox = new ComboBox<>();
        for (var account : engine.accountManager().all()) {
            accountBox.getItems().add(account.getOwnerId());
        }
        accountBox.setValue(accountBox.getItems().isEmpty() ? null : accountBox.getItems().get(0));

        ComboBox<String> symbolBox = new ComboBox<>();
        symbolBox.getItems().addAll(engine.getSymbols());
        symbolBox.setValue(defaultSymbol);

        ComboBox<String> sideBox = new ComboBox<>();
        sideBox.getItems().addAll("买入", "卖出");
        sideBox.setValue("买入");

        BigDecimal latest = engine.lastPrice(defaultSymbol);
        TextField priceField = new TextField(
                (latest == null ? Config.initialPrice(defaultSymbol) : latest).toPlainString());
        TextField qtyField = new TextField("100");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12, 6, 6, 6));
        grid.addRow(0, new Label("账户"), accountBox);
        grid.addRow(1, new Label("股票"), symbolBox);
        grid.addRow(2, new Label("方向"), sideBox);
        grid.addRow(3, new Label("价格"), priceField);
        grid.addRow(4, new Label("数量"), qtyField);

        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(button -> {
            if (button != okType) {
                return null;
            }
            try {
                BigDecimal price = new BigDecimal(priceField.getText().trim());
                int quantity = Integer.parseInt(qtyField.getText().trim());
                Side side = "买入".equals(sideBox.getValue()) ? Side.BUY : Side.SELL;

                SubmitResult result = engine.submitOrder(accountBox.getValue(),
                        symbolBox.getValue(), side, price, quantity);

                return accountBox.getValue() + " " + sideBox.getValue() + " "
                        + symbolBox.getValue() + " " + quantity + " 股 @ " + price.toPlainString()
                        + " → " + result.getOrder().getStatus()
                        + "，成交 " + result.getTrades().size() + " 笔";
            } catch (NumberFormatException e) {
                return "价格或数量格式不对，没有提交";
            } catch (RuntimeException e) {
                return "下单被拒：" + e.getMessage();
            }
        });

        return dialog.showAndWait();
    }
}
