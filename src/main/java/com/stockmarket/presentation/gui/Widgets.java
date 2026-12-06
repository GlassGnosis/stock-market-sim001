package com.stockmarket.presentation.gui;

import com.stockmarket.business.model.Money;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;

/**
 * 界面用的小零件：配色、卡片、文字样式。
 *
 * <p>全部写成常量 + 静态方法，是为了让主窗口那边只关心「放什么」，
 * 不用每次重复写一长串 -fx- 样式。
 */
final class Widgets {

    static final String FONT = "Microsoft YaHei UI";

    static final String BG = "#eef1f5";
    static final String CARD = "#ffffff";
    static final String BORDER = "#e4e8ef";

    static final String TEXT = "#1f2328";
    static final String MUTED = "#6b7280";

    /** 中国习惯：涨是红，跌是绿 */
    static final String UP = "#d1242f";
    static final String DOWN = "#1a7f37";
    static final String FLAT = "#57606a";

    static final String ACCENT = "#1f6feb";
    static final String ACCENT_SOFT = "#e8f0fe";

    private Widgets() {
    }

    /** 一张白卡片：圆角、浅阴影、带标题 */
    static VBox card(String heading, Node body) {
        Label title = new Label(heading);
        title.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: " + TEXT + ";");

        VBox box = new VBox(8, title, body);
        box.setPadding(new Insets(12, 14, 14, 14));
        box.setStyle("-fx-background-color: " + CARD + ";"
                + "-fx-background-radius: 10;"
                + "-fx-border-color: " + BORDER + ";"
                + "-fx-border-radius: 10;"
                + "-fx-effect: dropshadow(gaussian, rgba(20,30,50,0.05), 10, 0, 0, 2);");
        VBox.setVgrow(body, Priority.ALWAYS);
        return box;
    }

    static Label text(String value, double size, String color, boolean bold) {
        Label label = new Label(value);
        label.setStyle("-fx-font-size: " + size + "px;"
                + "-fx-text-fill: " + color + ";"
                + (bold ? "-fx-font-weight: bold;" : "")
                + "-fx-font-family: '" + FONT + "';");
        return label;
    }

    static Label caption(String value) {
        return text(value, 11.5, MUTED, false);
    }

    /** 横向撑满的空白，用来把左右两组元素推开 */
    static Region spring() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    static HBox row(Node... nodes) {
        HBox box = new HBox(8, nodes);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    /** 金额统一两位小数 */
    static String money(BigDecimal value) {
        return value == null ? "—" : Money.fmt(value);
    }

    /** 涨跌色：正红负绿零灰 */
    static String colorOf(BigDecimal delta) {
        if (delta == null || delta.signum() == 0) {
            return FLAT;
        }
        return delta.signum() > 0 ? UP : DOWN;
    }

    /** 带符号的涨跌，例如 +0.30 / -0.12 */
    static String signed(BigDecimal delta) {
        if (delta == null) {
            return "—";
        }
        String text = Money.fmt(delta.abs());
        return delta.signum() >= 0 ? "+" + text : "-" + text;
    }
}
