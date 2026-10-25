package com.stockmarket.business.model;


/**
 * 买卖方向（Side）。
 *
 * <p>订单只有两个方向：买入（BUY）和卖出（SELL）。
 * 用「枚举（enum）」而不是字符串 "BUY" 的好处是：
 * <ul>
 *   <li>写错编译器会直接报错，不会等到运行时才发现拼错了 "BUYY"；</li>
 *   <li>取值范围被严格限定为这两个值，代码更安全。</li>
 * </ul>
 */
public enum Side {

    /** 买入 */
    BUY,

    /** 卖出 */
    SELL;

    /**
     * 返回相反的方向：BUY -> SELL，SELL -> BUY。
     *
     * <p>撮合引擎里非常常用：收到买单时，要去「卖盘」里找对手方。
     * 枚举里同样可以写方法，这是 Java 枚举比 C 语言枚举强大的地方。
     */
    public Side opposite() {
        return this == BUY ? SELL : BUY;
    }
}
