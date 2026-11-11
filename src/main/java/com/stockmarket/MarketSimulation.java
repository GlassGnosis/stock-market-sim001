package com.stockmarket;

import com.stockmarket.presentation.ConsoleView;


public final class MarketSimulation {

    private MarketSimulation() {

    }

    public static void main(String[] args) {
        ConsoleView.forceUtf8Console();
        new ConsoleView().run();
    }
}
