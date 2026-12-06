package com.stockmarket;

import com.stockmarket.presentation.AgentDemo;
import com.stockmarket.presentation.ConsoleView;
import com.stockmarket.presentation.SimpleDemo;


public final class MarketSimulation {

    private MarketSimulation() {

    }

    /**
     * 统一入口，用第一个参数选跑哪个：
     * <pre>
     *   （不写） 完整控制台演示，十个小节
     *   gui      图形界面
     *   agent    多智能体命令行演示
     *   demo     一屏版的撮合示范
     * </pre>
     */
    public static void main(String[] args) {
        ConsoleView.forceUtf8Console();
        String mode = args.length > 0 ? args[0].trim().toLowerCase() : "console";

        switch (mode) {
            case "gui" -> launchGui();
            case "agent" -> AgentDemo.main(new String[0]);
            case "demo" -> SimpleDemo.main(new String[0]);
            default -> new ConsoleView().run();
        }
    }

    /**
     * 用反射启动图形界面。
     *
     * <p>不直接 {@code new GuiLauncher()} 是因为：命令行模式下如果没有把
     * JavaFX 加进 module-path，直接引用这个类会在启动时就报
     * NoClassDefFoundError——明明只是想跑控制台演示。
     * 用反射把加载推迟到真正需要的时候。
     */
    private static void launchGui() {
        try {
            Class<?> launcher = Class.forName("com.stockmarket.presentation.gui.GuiLauncher");
            launcher.getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        } catch (ClassNotFoundException e) {
            System.out.println("找不到界面类，请确认 target/classes 已编译完整。");
        } catch (ReflectiveOperationException e) {
            System.out.println("界面启动失败：" + e.getCause());
            System.out.println("如果提示缺 JavaFX，请用 run-gui.bat 启动，"
                    + "它会把 lib/javafx 加进模块路径。");
        }
    }
}
