package com.stockmarket;

import com.stockmarket.presentation.ConsoleView;

/**
 * 程序入口（启动器）。
 *
 * <p>重构后这个类只剩一行有意义的代码——<b>把控制权交给表示层</b>。
 *
 * <p>为什么入口不直接写演示逻辑？因为“怎么启动”和“启动后展示什么”
 * 是两件事。启动器属于部署关注点，演示流程属于表示层。
 * 分开以后，将来加 JavaFX 只要再写一个启动器调 {@code JavaFxView}，
 * 这个类的结构不用变。
 */
public final class MarketSimulation {

    private MarketSimulation() {
        // 启动器不需要被实例化
    }

    public static void main(String[] args) {
        ConsoleView.forceUtf8Console();   // 必须第一行，否则 Windows 控制台中文乱码
        new ConsoleView().run();
    }
}
