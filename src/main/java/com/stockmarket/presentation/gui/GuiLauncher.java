package com.stockmarket.presentation.gui;

import javafx.application.Application;

/**
 * 图形界面的启动入口。
 *
 * <p>为什么不让 {@link StockMarketApp} 自己带 main？因为当主类直接继承
 * {@code Application} 时，JVM 会检查 JavaFX 运行时模块，用 {@code java -cp}
 * 的方式启动会报「JavaFX runtime components are missing」。
 * 换成这个普通类去调 {@code launch}，classpath 模式也能正常起来。
 */
public final class GuiLauncher {

    private GuiLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(StockMarketApp.class, args);
    }
}
