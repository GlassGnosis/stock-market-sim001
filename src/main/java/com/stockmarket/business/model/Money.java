package com.stockmarket.business.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 金额显示工具类。
 *
 * <p><b>为什么需要它？</b>
 * 用 {@code System.out.println(245.30)} 打印出来是 {@code 245.3}——末尾的 0 丢了。
 * 因为计算机把它当成「数学上的数」，而数学里 245.3 和 245.30 是同一个数。
 * 但股票报价必须显示两位小数，所以输出前统一「四舍五入保留 2 位」再转成字符串。
 *
 * <p>这个类是「工具类（utility class）」：只提供静态方法，不需要创建对象，
 * 所以构造函数被声明为 private，防止别人 new 它。
 */
public final class Money {

    private Money() {
        // 工具类不允许被实例化
    }

    /** 把金额格式化成两位小数的字符串，例如 245.3 -> "245.30"，175 -> "175.00" */
    public static String fmt(BigDecimal value) {
        if (value == null) {
            return "-";
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** 把整数数量格式化成带千分位的字符串，例如 1000000 -> "1,000,000" */
    public static String qty(long value) {
        return String.format("%,d", value);
    }
}
