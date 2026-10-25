package com.stockmarket.business.model;


/**
 * 订单类型（OrderType）。
 *
 * <ul>
 *   <li><b>LIMIT（限价单）</b>：必须指定价格。价格不到位就挂在订单簿里等待。</li>
 *   <li><b>MARKET（市价单）</b>：不指定价格，立即以对手方最优价成交。
 *       按课程要求属于「进阶功能（5 分）」，本阶段暂不实现。</li>
 * </ul>
 */
public enum OrderType {

    /** 限价单（基础功能，已实现） */
    LIMIT,

    /** 市价单（进阶功能，待实现） */
    MARKET
}
