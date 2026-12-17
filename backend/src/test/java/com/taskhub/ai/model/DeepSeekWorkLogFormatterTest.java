package com.taskhub.ai.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class DeepSeekWorkLogFormatterTest {
    private final ObjectMapper json = new ObjectMapper();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneOffset.UTC);
    private final LocalDate date = LocalDate.of(2026, 12, 16);
    private final List<String> labels = List.of("创建任务：整理材料", "更新任务：接口复核");

    private String reply(String content) throws Exception {
        return json.writeValueAsString(Map.of("choices", List.of(Map.of(
                "finish_reason", "stop", "message", Map.of("content", content)))));
    }

    @Test
    void disabledNeverCallsTransport() {
        var formatter = new DeepSeekWorkLogFormatter(json, false, "fake-key", "fixture",
                request -> { throw new AssertionError("external call is disabled"); }, clock);
        assertThat(formatter.formatToday(date, labels)).isEmpty();
    }

    @Test
    void outputCanOnlySelectExistingGroundedLines() throws Exception {
        String response = reply("{\"order\":[2,1]}");
        var formatter = new DeepSeekWorkLogFormatter(json, true, "fake-key", "fixture", request -> {
            assertThat(request.uri().toString()).isEqualTo("https://api.deepseek.com/chat/completions");
            assertThat(request.headers().firstValue("Authorization")).contains("Bearer fake-key");
            return response;
        }, clock);
        assertThat(formatter.formatToday(date, labels)).contains("• 更新任务：接口复核\n• 创建任务：整理材料");
    }

    @Test
    void invalidDuplicateInventedOrUnavailableResponsesFallBack() throws Exception {
        for (String content : List.of("{\"order\":[3]}", "{\"order\":[1,1]}", "{\"order\":[\"1\"]}", "{\"text\":\"unverified\"}")) {
            String response = reply(content);
            var f = new DeepSeekWorkLogFormatter(json, true, "fake-key", "fixture", request -> response, clock);
            assertThat(f.formatToday(date, labels)).isEmpty();
        }
        var timeout = new DeepSeekWorkLogFormatter(json, true, "fake-key", "fixture",
                request -> { throw new java.net.http.HttpTimeoutException("fixture"); }, clock);
        assertThat(timeout.formatToday(date, labels)).isEmpty();
    }

    @Test
    void perProcessBudgetStopsRepeatedProviderCalls() throws Exception {
        String response = reply("{\"order\":[1]}");
        var count = new AtomicInteger();
        var formatter = new DeepSeekWorkLogFormatter(json, true, "fake-key", "fixture", request -> {
            count.incrementAndGet();
            return response;
        }, clock);
        for (int i = 0; i < 15; i++) formatter.formatToday(date, labels);
        assertThat(count).hasValue(10);
    }
}
