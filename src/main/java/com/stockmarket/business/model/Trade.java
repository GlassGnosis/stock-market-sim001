package com.stockmarket.business.model;

import java.math.BigDecimal;

/**
 * 成交记录（Trade）—— 撮合引擎成功撮合一对买卖订单后产生的「凭证」。
 *
 * <p>一条成交记录必须同时记录：谁买的、谁卖的、成交价是多少、成交了多少股。
 * 有了它，之后才能算持仓、算盈亏、导出 CSV 日志。
 *
 * <p>注意：{@code price} 一定是<b>先挂单的那一方（被动方）</b>的报价，
 * 这是撮合规则的核心，而不是后到的订单报的价。
 */
public class Trade {

    /** 成交序号，按发生顺序递增 */
    private final long sequence;

    /** 股票代码 */
    private final String symbol;

    /** 买方订单编号 */
    private final long buyOrderId;

    /** 卖方订单编号 */
    private final long sellOrderId;

    /** 买方账户标识 */
    private final String buyerId;

    /** 卖方账户标识 */
    private final String sellerId;

    /** 成交价（被动方报价） */
    private final BigDecimal price;

    /** 成交数量 */
    private final int quantity;

    public Trade(long sequence, String symbol, long buyOrderId, long sellOrderId,
                 String buyerId, String sellerId, BigDecimal price, int quantity) {
        this.sequence = sequence;
        this.symbol = symbol;
        this.buyOrderId = buyOrderId;
        this.sellOrderId = sellOrderId;
        this.buyerId = buyerId;
        this.sellerId = sellerId;
        this.price = price;
        this.quantity = quantity;
    }

    /** 成交金额 = 成交价 x 成交数量 */
    public BigDecimal amount() {
        return price.multiply(BigDecimal.valueOf(quantity));
    }

    /**
     * 把本笔成交拼成一行 CSV。
     *
     * <p>为什么这个转换放在这里、而不是放在数据层？
     * 因为数据层（HistoryRecorder、IOManager）刻意<b>不认识</b> Trade 这个类，
     * 它只收发字符串。让业务对象自己描述“我该怎么被记录”，
     * 依赖方向就永远是 业务层 → 数据层，不会反过来。
     *
     * <p>CSV 列顺序：序号,股票,成交价,数量,金额,买单号,卖单号,买方,卖方
     */
    public String toCsvRow() {
        return sequence + "," + symbol + "," + price.toPlainString() + "," + quantity
                + "," + amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                + "," + buyOrderId + "," + sellOrderId + "," + buyerId + "," + sellerId;
    }

    /** CSV 表头，和 {@link #toCsvRow()} 的列一一对应 */
    public static String csvHeader() {
        return "sequence,symbol,price,quantity,amount,buyOrderId,sellOrderId,buyerId,sellerId";
    }

    public long getSequence() {
        return sequence;
    }

    public String getSymbol() {
        return symbol;
    }

    public long getBuyOrderId() {
        return buyOrderId;
    }

    public long getSellOrderId() {
        return sellOrderId;
    }

    public String getBuyerId() {
        return buyerId;
    }

    public String getSellerId() {
        return sellerId;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public int getQuantity() {
        return quantity;
    }

    @Override
    public String toString() {
        return "成交#" + sequence + "  " + symbol
                + "  " + Money.fmt(price) + " x " + quantity + " 股"
                + "  （买方单#" + buyOrderId + " 对 卖方单#" + sellOrderId + "，"
                + "金额 " + Money.fmt(amount()) + "）";
    }
}
