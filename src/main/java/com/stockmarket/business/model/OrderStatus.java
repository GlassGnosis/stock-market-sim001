package com.stockmarket.business.model;


/**
 * 订单状态（OrderStatus）。
 *
 * <p>一张订单从提交到结束，只会经历下面这几种状态。
 * 把这个「状态机」独立成枚举，可以让后续的撤单、日志、界面显示都有统一的依据。
 */
public enum OrderStatus {

    /** 新建：刚提交，尚未成交，可能正挂在订单簿里等待 */
    NEW,

    /** 部分成交：成交了一部分，剩余部分仍挂在订单簿里 */
    PARTIALLY_FILLED,

    /** 完全成交：全部数量都已成交，将从订单簿中移除 */
    FILLED,

    /** 已撤销：被用户主动撤销（进阶功能，待实现） */
    CANCELLED
}
