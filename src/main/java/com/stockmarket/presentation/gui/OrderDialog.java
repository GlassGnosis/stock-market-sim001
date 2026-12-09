package com.stockmarket.presentation.gui;

import com.stockmarket.business.MatchingEngine;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.SubmitResult;
import com.stockmarket.data.Config;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 手动下单对话框。
 *
 * <p>它只是把「填表」翻译成一次 {@code submitOrder} 调用，
 * 校验、冻结、撮合全在业务层，界面这边不重复判断——否则两处规则迟早不一致。
 *
 * <p>返回的是 {@link SubmitResult} 而不是一句字符串：
 * 下单结果里带着「这一单产生了哪几笔成交」，回执窗口要拿它逐笔摊开。
 * 校验失败时<b>不关闭对话框</b>，把原因写在表单下面，方便改个数字直接重试。
 */
class OrderDialog {

    private final MatchingEngine engine;
    private final String defaultSymbol;

    OrderDialog(MatchingEngine engine, String defaultSymbol) {
        this.engine = engine;
        this.defaultSymbol = defaultSymbol;
    }

    Optional<SubmitResult> showAndWait() {
        Dialog<SubmitResult> dialog = new Dialog<>();
        dialog.setTitle("手动下单");
        dialog.setHeaderText("限价单：能成交就立刻成交，成交价取对手方挂单价");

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

        Label errorLabel = new Label();
        errorLabel.setWrapText(true);
        // 宽度给死，别让标签按整句的长度去撑表格：撑出来的宽度比对话框还大，
        // 结果就是文字顶到窗口右边被裁掉，连换行都轮不上。
        errorLabel.setPrefWidth(472);
        errorLabel.setMinHeight(Region.USE_PREF_SIZE);
        errorLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #b42318;");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12, 6, 6, 6));
        // 第二列吃掉剩余宽度，输入框才会跟着对话框一起变宽，不然右边空一大片
        ColumnConstraints c0 = new ColumnConstraints();
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        c1.setFillWidth(true);
        grid.getColumnConstraints().addAll(c0, c1);
        grid.addRow(0, new Label("账户"), accountBox);
        grid.addRow(1, new Label("股票"), symbolBox);
        grid.addRow(2, new Label("方向"), sideBox);
        grid.addRow(3, new Label("价格"), priceField);
        grid.addRow(4, new Label("数量"), qtyField);

        VBox content = new VBox(10, grid, errorLabel);
        content.setPrefWidth(492);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(548);
        dialog.setResizable(true);

        // 点「提交」先跑一遍业务层：成功才关窗，失败留住输入并显示原因。
        // 用事件过滤器而不是 resultConverter，就是为了在校验失败时能拦下关闭动作。
        //
        // 注意：Result 必须通过 resultConverter 交出去。只在过滤器里调 setResult，
        // JavaFX 关窗时还会拿按钮类型再覆盖一次（getResultConverter() 为 null 时
        // 直接把 ButtonType 当结果），调用方拿到的是 ButtonType 而不是 SubmitResult。
        final SubmitResult[] submitted = new SubmitResult[1];
        Button okButton = (Button) dialog.getDialogPane().lookupButton(okType);
        okButton.addEventFilter(ActionEvent.ACTION, event -> {
            errorLabel.setText("");
            try {
                BigDecimal price = new BigDecimal(priceField.getText().trim());
                int quantity = Integer.parseInt(qtyField.getText().trim());
                Side side = "买入".equals(sideBox.getValue()) ? Side.BUY : Side.SELL;
                submitted[0] = engine.submitOrder(accountBox.getValue(),
                        symbolBox.getValue(), side, price, quantity);
            } catch (NumberFormatException e) {
                event.consume();
                errorLabel.setText("价格或数量格式不对，应该填数字，例如 175.00 和 100。");
            } catch (RuntimeException e) {
                event.consume();
                errorLabel.setText(e.getMessage());
            }
        });
        dialog.setResultConverter(buttonType -> buttonType == okType ? submitted[0] : null);

        return dialog.showAndWait();
    }
}
