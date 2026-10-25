package com.stockmarket;

import com.stockmarket.presentation.ConsoleView;


public final class MarketSimulation {

    private MarketSimulation() {
        // 启动器不需要被实例化
    }

    public static void main(String[] args) {
        ConsoleView.forceUtf8Console();   // 必须第一行，否则 Windows 控制台中文乱码
        new ConsoleView().run();
    }
}
