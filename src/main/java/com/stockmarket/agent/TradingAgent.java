package com.stockmarket.agent;

import com.stockmarket.business.MarketDataPublisher;

/**
 * 智能体（TradingAgent）—— 会用行情、会自己下单的「人」。
 *
 * <p>作业 5.x 要求的是「多个智能体并发交易」。要能做到这件事，
 * 一个智能体至少得有三样东西：
 * <ul>
 *   <li><b>一双眼睛</b>：订阅行情，知道刚才成交在什么价（{@link #onMarketData}）；</li>
 *   <li><b>一个脑子</b>：根据看到的东西决定买还是卖（{@link #decide}）；</li>
 *   <li><b>一张嘴</b>：把想法说清楚，界面和日志才有的可看（{@link #lastThought}）。</li>
 * </ul>
 *
 * <p>注意这里<b>没有</b>「下单」这个动作。下单交给 {@code AgentRunner} 统一执行，
 * 因为下单会抛异常（钱不够、股票不够），要统一兜住；
 * 而决策本身是纯计算，可以被测试反复调用。
 */
public interface TradingAgent extends MarketDataPublisher.Listener {

    /** 账户名，同时也是它在系统里的身份 */
    String id();

    /** 它盯的是哪只股票 */
    String symbol();

    /** 策略名，界面上显示用 */
    String strategyName();

    /** 基于当前掌握的信息做一次决策；没有想法时返回 null */
    AgentDecision decide();

    /** 最近一次决策的理由 */
    String lastThought();

    /** 一共决策了多少次 */
    int decisionCount();
}
