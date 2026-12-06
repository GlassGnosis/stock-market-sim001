package com.stockmarket.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * 配置读取器（对应作业 6.1 节 config.properties）。
 *
 * <p>作用很简单：把 {@code src/main/resources/config.properties} 里的键值对读进内存，
 * 然后提供一组「有类型的」getter，让其他类不用自己解析字符串。
 *
 * <p><b>「类型」是什么意思？</b>
 * 配置文件里全是文本，读出来是字符串 {@code "300"}、{@code "175.50"}。
 * 而程序需要的是 int、BigDecimal。这个类负责把字符串转成对应的类型，
 * 别处直接 {@code Config.simulationDurationSeconds()} 就能拿到 int。
 *
 * <p><b>为什么用 static？</b>
 * 配置在整个程序里只有一份，不需要 new 出多个对象。
 * 所以字段和方法都声明成 {@code static}，直接用类名调用。
 */
public final class Config {

    /** 存放从文件读进来的所有键值对。final 表示这个对象引用不会变，内容可以变。 */
    private static final Properties PROPS = new Properties();

    /**
     * 静态初始化块：类被第一次使用时自动执行一次，且只执行一次。
     * 所以配置文件只读一次，之后一直用内存里的这份。
     */
    static {
        try (InputStream raw = Config.class.getClassLoader()
                .getResourceAsStream("config.properties")) {

            if (raw == null) {
                throw new IllegalStateException(
                        "找不到 config.properties。它必须出现在类路径（target/classes）上，"
                                + "IDEA 里执行「构建 → 重新构建项目」会把 src/main/resources 复制过去");
            }

            // 用 InputStreamReader 指定 UTF-8，避免中文注释/中文值乱码。
            // 如果直接 PROPS.load(raw)，Java 会按 ISO-8859-1 解析，中文就废了。
            PROPS.load(new InputStreamReader(raw, StandardCharsets.UTF_8));

        } catch (IOException e) {
            throw new IllegalStateException("读取 config.properties 失败", e);
        }
    }

    /** 私有构造方法：禁止外部 new Config()，因为这个类只提供静态方法。 */
    private Config() {
    }

    // ==================================================================
    // 股票
    // ==================================================================

    /** 读取股票清单，把 "AAPL,GOOGL,TSLA" 拆成一个列表。 */
    public static List<String> stockSymbols() {
        List<String> symbols = new ArrayList<>();
        for (String part : PROPS.getProperty("stocks", "").split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                symbols.add(trimmed);
            }
        }
        return symbols;
    }

    /** 取某只股票的初始价格。配置里没写这只股票就报错，避免悄悄用错价格。 */
    public static BigDecimal initialPrice(String symbol) {
        String raw = PROPS.getProperty(symbol);
        if (raw == null) {
            throw new IllegalArgumentException("配置里没有股票 " + symbol + " 的初始价格");
        }
        return new BigDecimal(raw.trim());
    }

    // ==================================================================
    // 模拟参数
    // ==================================================================

    public static double simulationSpeed() {
        return Double.parseDouble(PROPS.getProperty("simulation.speed", "1.0").trim());
    }

    public static int simulationDurationSeconds() {
        return integer("simulation.duration", 300);
    }

    // ==================================================================
    // 智能体
    // ==================================================================

    public static int humanCount() {
        return integer("agent.human.count", 2);
    }

    public static BigDecimal humanInitialBalance() {
        return money("agent.human.initial.balance", "100000.00");
    }

    public static int aiCount() {
        return integer("agent.ai.count", 3);
    }

    public static BigDecimal aiInitialBalance() {
        return money("agent.ai.initial.balance", "50000.00");
    }

    public static int aiDecisionIntervalSeconds() {
        return integer("agent.ai.decision.interval", 3);
    }

    // ==================================================================
    // LLM（第 5 阶段才用）
    // ==================================================================

    public static String llmEndpoint() {
        return PROPS.getProperty("llm.endpoint", "").trim();
    }

    /** 模型名，默认给 DeepSeek 的对话模型 */
    public static String llmModel() {
        return PROPS.getProperty("llm.model", "deepseek-chat").trim();
    }

    /** 配了 key 才启用大模型交易员，没配就用规则策略 */
    public static boolean llmReady() {
        return !llmApiKey().isBlank() && !llmEndpoint().isBlank();
    }

    public static long llmRateLimitMillis() {
        return Long.parseLong(PROPS.getProperty("llm.rate.limit.ms", "1000").trim());
    }

    /**
     * API Key 优先读环境变量 LLM_API_KEY（配置里写 ${LLM_API_KEY} 这种占位符时，
     * 就说明密钥不进版本库，从环境变量取）。
     */
    public static String llmApiKey() {
        String fromEnv = System.getenv("LLM_API_KEY");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv.trim();
        }
        return PROPS.getProperty("llm.api.key", "").trim();
    }

    // ==================================================================
    // 内部工具方法：统一处理「配置缺项时用默认值」和「类型转换」
    // ==================================================================

    private static int integer(String key, int fallback) {
        return Integer.parseInt(PROPS.getProperty(key, String.valueOf(fallback)).trim());
    }

    private static BigDecimal money(String key, String fallback) {
        return new BigDecimal(PROPS.getProperty(key, fallback).trim());
    }

    // ==================================================================
    // 自测入口：跑一下这个 main，就能确认配置读对了
    // ==================================================================

    public static void main(String[] args) {
        System.out.println("配置读取自测");
        System.out.println("--------------------------------------------");
        System.out.println("股票清单：" + stockSymbols());
        for (String symbol : stockSymbols()) {
            System.out.println("    " + symbol + "  初始价 " + initialPrice(symbol));
        }
        System.out.println("模拟时长：" + simulationDurationSeconds() + " 秒"
                + "，时间倍率 " + simulationSpeed());
        System.out.println("人工经纪商：" + humanCount() + " 个，每人初始资金 "
                + humanInitialBalance());
        System.out.println("AI 交易员：" + aiCount() + " 个，每人初始资金 "
                + aiInitialBalance() + "，每 " + aiDecisionIntervalSeconds() + " 秒决策一次");
        System.out.println("LLM 接口：" + llmEndpoint());
        System.out.println("LLM 限流：" + llmRateLimitMillis() + " 毫秒/次");
        System.out.println("--------------------------------------------");
        System.out.println("全读出来了，说明配置文件和代码都对得上。");
    }
}
