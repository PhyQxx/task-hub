package com.taskhub.ai.admin;

import java.net.URI;
import java.util.List;

/** Endpoints and supported JSON-capable text models are owned by the server, never supplied by clients. */
public enum AiProvider {
    deepseek("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-flash", "deepseek-v4-pro",
        "deepseek-v4-flash"),
    glm("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4/chat/completions", "glm-4.7", "glm-4.7-flashx");

    final String label;
    final URI endpoint;
    final List<String> models;

    AiProvider(String label, String endpoint, String... models) {
        this.label = label;
        this.endpoint = URI.create(endpoint);
        this.models = List.of(models);
    }
}
