package com.stockmarket.agent.llm;

/**
 * 大模型客户端：给一段提示词，返回一段文字。
 *
 * <p>抽成接口是为了两件事：一是测试时能换成假客户端，不用真联网；
 * 二是以后换厂商（DeepSeek、通义、本地模型）只换实现类，智能体那边一行不用改。
 */
public interface LlmClient {

    /**
     * 发一次对话请求。
     *
     * @param prompt 提示词
     * @return 模型回复的正文
     * @throws Exception 网络错误、鉴权失败、返回格式不对都会抛
     */
    String chat(String prompt) throws Exception;
}
