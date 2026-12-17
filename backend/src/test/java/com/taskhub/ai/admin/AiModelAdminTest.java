package com.taskhub.ai.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

class AiModelAdminTest {
    @Test
    void settingsAreFailClosedBudgetCountersDoNotAttemptWithoutAuthorization() throws Exception {
        var ds=new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:taskhub-ai-admin;MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc=new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE projects (project_id VARCHAR(64) PRIMARY KEY)");
        jdbc.update("INSERT INTO projects VALUES (?)","project-a");
        var config=new AiModelConfig(jdbc,true,"synthetic-secret","synthetic-glm-secret");
        var json=new ObjectMapper();
        var gateway=new BoundedModelGateway(config,json);
        assertThat(config.read().available()).isFalse();
        assertThat(gateway.complete("copilot","project-a","instruction",json.createObjectNode())).isEmpty();
        for (String statement: Files.readString(Path.of("migrations","ai_model_config_v1.sql")).split(";"))
            if (!statement.isBlank()) jdbc.execute(statement);
        assertThat(config.read().available()).isFalse();
        jdbc.execute(Files.readString(Path.of("migrations","ai_model_provider_v2.sql")).lines()
            .filter(line -> !line.startsWith("--")).findFirst().orElseThrow());
        assertThat(config.read().available()).isFalse();
        migrate(jdbc,"ai_model_custom_v3.sql");
        var update=new AiModelConfig.Update(0L,AiProvider.deepseek,"deepseek-flash",true,Set.of("copilot"),Set.of("project-a"));
        assertThat(config.update(update)).isEqualTo(1);
        assertThat(config.update(update)).isZero();
        assertThat(config.valid(new AiModelConfig.Update(1L,AiProvider.deepseek,"deepseek-flash",true,Set.of("copilot"),Set.of("project-b")))).isFalse();
        assertThat(gateway.complete("SCHEDULE","project-a","instruction",json.createObjectNode())).isEmpty();
        assertThat(gateway.complete("copilot","project-b","instruction",json.createObjectNode())).isEmpty();
        assertThat(gateway.metrics().attempted()).isZero();
        assertThat(json.writeValueAsString(config.read())).doesNotContain("synthetic-secret");
        var deepseekRequest = gateway.requestFor(config.snapshot(), "JSON", "{}");
        assertThat(deepseekRequest.uri().toString()).isEqualTo("https://api.deepseek.com/chat/completions");
        assertThat(deepseekRequest.headers().firstValue("Authorization")).contains("Bearer synthetic-secret");
        assertThat(config.valid(new AiModelConfig.Update(1L,AiProvider.glm,"invalid model",false,Set.of(),Set.of()))).isFalse();
        var enabledSwitch = new AiModelConfig.Update(1L,AiProvider.glm,"glm-4.7",true,Set.of("copilot"),Set.of("project-a"));
        assertThat(config.update(enabledSwitch)).isZero();
        assertThat(config.update(new AiModelConfig.Update(1L,AiProvider.glm,"glm-4.7",false,Set.of(),Set.of()))).isEqualTo(1);
        assertThat(config.read().enabled()).isFalse();
        assertThat(config.read().projects()).isEmpty();
        assertThat(config.read().scenes()).isEmpty();
        var mockGlmRequest = gateway.requestFor(config.snapshot(), "JSON", "{}");
        assertThat(mockGlmRequest.uri().toString()).isEqualTo("https://open.bigmodel.cn/api/paas/v4/chat/completions");
        assertThat(mockGlmRequest.headers().firstValue("Authorization")).contains("Bearer synthetic-glm-secret");
        assertThat(json.writeValueAsString(config.read())).doesNotContain("synthetic-glm-secret");
        var noGlmSecret=new AiModelConfig(jdbc,true,"synthetic-secret","");
        assertThat(noGlmSecret.read().credentialConfigured()).isFalse();
        assertThatThrownBy(() -> noGlmSecret.update(new AiModelConfig.Update(2L,AiProvider.glm,"glm-4.7",true,
            Set.of("copilot"),Set.of("project-a")))).isInstanceOf(IllegalArgumentException.class);
        var admin=new AiModelAdminController(config,gateway,json);
        assertThat(admin.read(null).getCode()).isEqualTo(403);
        assertThat(admin.save(update,null).getCode()).isEqualTo(403);
        assertThat(admin.metrics(null).getCode()).isEqualTo(403);
        assertThat(admin.test(null).getCode()).isEqualTo(403);
    }

    private static void migrate(JdbcTemplate jdbc, String name) throws Exception {
        var source=Files.readString(Path.of("migrations",name)).replaceAll("(?m)^--[^\n]*","");
        for(String statement:source.split(";")) if(!statement.isBlank()) jdbc.execute(statement);
    }

    @Test
    void customEndpointKeyAndThinkingStayScopedWithoutCallingNetwork() throws Exception {
        var ds=new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:taskhub-ai-custom;MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc=new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE projects (project_id VARCHAR(64) PRIMARY KEY)");
        jdbc.update("INSERT INTO projects VALUES (?)","project-a");
        for (String migration : new String[]{"ai_model_config_v1.sql","ai_model_provider_v2.sql","ai_model_custom_v3.sql"})
            migrate(jdbc,migration);
        String crypto=java.util.Base64.getEncoder().encodeToString(new byte[32]);
        String proxy="https://model.example.com/v1";
        var cfg=new AiModelConfig(jdbc,true,"official-deepseek","official-glm",proxy,crypto);
        var json=new ObjectMapper();
        var gateway=new BoundedModelGateway(cfg,json);
        assertThat(cfg.read().allowedProjects()).containsExactly("project-a");
        var selected=new AiModelConfig.Update(0L,AiProvider.deepseek,"custom/model:1",false,Set.of(),Set.of(),proxy,
            AiModelConfig.Thinking.enabled,"fixture-token",false);
        assertThat(cfg.valid(selected)).isTrue();
        assertThat(cfg.update(selected)).isOne();
        var current=cfg.read();
        assertThat(current.apiEndpoint()).isEqualTo(proxy+"/chat/completions");
        assertThat(current.endpointAllowed()).isTrue();
        assertThat(current.credentialStored()).isTrue();
        assertThat(current.credentialConfigured()).isTrue();
        assertThat(json.writeValueAsString(current)).doesNotContain("fixture-token","official-deepseek","encrypted_api_key");
        assertThat(jdbc.queryForObject("SELECT encrypted_api_key FROM ai_model_config WHERE id=1",String.class))
            .isNotBlank().doesNotContain("fixture-token");
        assertThat(gateway.requestFor(cfg.snapshot(),"JSON","{}").headers().firstValue("Authorization")).contains("Bearer fixture-token");
        assertThat(json.readTree(gateway.requestBody(current,"JSON","{}")).path("thinking").path("type").asText()).isEqualTo("enabled");
        assertThat(cfg.update(new AiModelConfig.Update(1L,AiProvider.deepseek,"custom/model:1",false,Set.of(),Set.of(),proxy,
            AiModelConfig.Thinking.providerDefault,"",false))).isOne();
        assertThat(cfg.snapshot().key()).isEqualTo("fixture-token");
        assertThat(json.readTree(gateway.requestBody(cfg.read(),"JSON","{}")).has("thinking")).isFalse();
        assertThat(cfg.update(new AiModelConfig.Update(2L,AiProvider.deepseek,"custom/model:1",true,Set.of("copilot"),
            Set.of("project-a"),"https://other.example.com/v1",AiModelConfig.Thinking.enabled,null,false))).isZero();
        assertThat(cfg.update(new AiModelConfig.Update(2L,AiProvider.deepseek,"custom/model:1",false,Set.of(),Set.of(),
            "https://other.example.com/v1",AiModelConfig.Thinking.disabled,null,false))).isOne();
        assertThat(cfg.read().endpointAllowed()).isFalse();
        assertThat(cfg.read().credentialStored()).isFalse();
        assertThat(cfg.snapshot().key()).isEmpty();
        assertThatThrownBy(() -> cfg.update(new AiModelConfig.Update(3L,AiProvider.deepseek,"valid",true,Set.of("copilot"),Set.of("project-a"),"https://other.example.com/v1",AiModelConfig.Thinking.disabled,"new-key",false))).isInstanceOf(IllegalArgumentException.class);
        assertThat(cfg.update(new AiModelConfig.Update(3L,AiProvider.glm,"glm-5.3-flash",false,Set.of(),Set.of(),
            "https://open.bigmodel.cn/api/coding/paas/v4",AiModelConfig.Thinking.providerDefault,"coding-fixture-key",false))).isOne();
        assertThat(cfg.read().endpointAllowed()).isTrue();
        assertThat(cfg.snapshot().key()).isEqualTo("coding-fixture-key");
        assertThat(cfg.read().projects()).isEmpty();
        for(String bad: java.util.List.of("http://example.com","https://127.0.0.1","https://user@example.com/path","https://example.com/?token=x","https://example.com/a/../b","https://host.local/v1"))
            assertThatThrownBy(() -> AiModelConfig.endpoint(AiProvider.deepseek,bad)).isInstanceOf(IllegalArgumentException.class);
    }
}
