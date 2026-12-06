package com.stockmarket.agent.llm;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 用 HTTP 调一个「OpenAI 兼容」的对话接口（DeepSeek、通义、Kimi 都是这个格式）。
 *
 * <p>请求体就三个字段：model、messages、temperature。
 * 不引第三方 JSON 库，因为整个项目只发一个固定结构的请求，
 * 为它多背一个依赖不值当——手工拼字符串足够，解析回复也只用到一个 content 字段。
 */
public class HttpLlmClient implements LlmClient {

    private final String endpoint;
    private final String apiKey;
    private final String model;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    public HttpLlmClient(String endpoint, String apiKey, String model) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String chat(String prompt) throws Exception {
        String body = "{\"model\":\"" + escape(model) + "\","
                + "\"messages\":[{\"role\":\"user\",\"content\":\"" + escape(prompt) + "\"}],"
                + "\"temperature\":0.2}";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .timeout(Duration.ofSeconds(25))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = http.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        if (response.statusCode() != 200) {
            throw new IllegalStateException("接口返回 " + response.statusCode() + "：" + brief(response.body()));
        }
        return extractContent(response.body());
    }

    /** JSON 字符串转义：引号、反斜杠、换行这三样不处理会拼坏请求体 */
    public static String escape(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * 从返回的 JSON 里取第一个 content 字段。
     *
     * <p>没用 JSON 库，所以只做最小解析：找到 "content" 后的引号，
     * 一路读到没有被反斜杠转义的结束引号，再把 \" \\ \n 还原。
     */
    public static String extractContent(String json) {
        int key = json.indexOf("\"content\"");
        if (key < 0) {
            throw new IllegalStateException("回复里没有 content 字段：" + brief(json));
        }
        int start = json.indexOf('"', key + 9);
        if (start < 0) {
            throw new IllegalStateException("回复格式不对：" + brief(json));
        }

        StringBuilder sb = new StringBuilder();
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(++i);
                switch (next) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    default -> sb.append(next);
                }
            } else if (c == '"') {
                return sb.toString();
            } else {
                sb.append(c);
            }
        }
        throw new IllegalStateException("content 没有正常结束：" + brief(json));
    }

    private static String brief(String text) {
        if (text == null) {
            return "（空）";
        }
        String oneLine = text.replace('\n', ' ').trim();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 120) + "…";
    }
}
