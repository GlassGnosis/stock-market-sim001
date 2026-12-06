package com.stockmarket.agent;

import com.stockmarket.business.model.Side;

import java.math.BigDecimal;

/**
 * 智能体的一次决策：想买还是想卖、什么价、多少股、为什么。
 *
 * <p>把「决策」和「下单」分开，是为了能单独测试：
 * 给定一段行情，智能体该不该出手、出什么价，这些都是纯计算，
 * 不需要真的建一个引擎、跑一个线程。
 *
 * @param side     方向
 * @param price    报价（限价）
 * @param quantity 股数
 * @param reason   一句话说明为什么这么决策，界面和日志里直接显示
 */
public record AgentDecision(Side side, BigDecimal price, int quantity, String reason) {
}
