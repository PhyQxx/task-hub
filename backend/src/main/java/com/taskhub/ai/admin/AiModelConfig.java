package com.taskhub.ai.admin;

import java.net.URI;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AiModelConfig {
    static final Set<String> SCENES = Set.of("decompose", "schedule", "copilot");
    private final JdbcTemplate db;
    private final boolean environmentEnabled;
    private final Map<AiProvider, String> keys;
    private final Set<String> allowedEndpoints;
    private final AiCredentialCipher cipher;

    @Autowired
    public AiModelConfig(JdbcTemplate db,
            @Value("${TASKHUB_AI_MODEL_ENABLED:false}") boolean environmentEnabled,
            @Value("${TASKHUB_AI_DEEPSEEK_API_KEY:${TASKHUB_AI_MODEL_KEY:}}") String deepseekKey,
            @Value("${TASKHUB_AI_GLM_API_KEY:}") String glmKey,
            @Value("${TASKHUB_AI_ALLOWED_ENDPOINTS:}") String endpoints,
            @Value("${TASKHUB_AI_CREDENTIAL_ENCRYPTION_KEY:}") String encryptionKey) {
        this.db = db;
        this.environmentEnabled = environmentEnabled;
        this.keys = Map.of(AiProvider.deepseek, deepseekKey.strip(), AiProvider.glm, glmKey.strip());
        var verified = new HashSet<String>();
        for (String value : split(endpoints)) {
            try { verified.add(endpoint(AiProvider.deepseek, value)); }
            catch (IllegalArgumentException invalid) { /* An invalid allowlist entry grants nothing. */ }
        }
        this.allowedEndpoints = Set.copyOf(verified);
        this.cipher = new AiCredentialCipher(encryptionKey);
    }

    AiModelConfig(JdbcTemplate db, boolean enabled, String deepseek, String glm) {
        this(db, enabled, deepseek, glm, "", "");
    }

    public enum Thinking { disabled, enabled, providerDefault }
    public record Config(long version, AiProvider provider, String modelName, boolean enabled, Set<String> scenes, Set<String> projects,
                         boolean environmentEnabled, boolean credentialConfigured, Set<String> allowedProjects, boolean available,
                         List<ProviderOption> providers, String apiEndpoint, Thinking thinkingMode, boolean endpointAllowed,
                         boolean credentialStored, boolean keyStorageAvailable) {}
    public record ProviderOption(AiProvider id, String label, List<String> models, boolean credentialConfigured, String defaultEndpoint) {}
    public record Update(Long version, AiProvider provider, String modelName, Boolean enabled, Set<String> scenes, Set<String> projects,
                         String apiEndpoint, Thinking thinkingMode, String apiKey, Boolean clearApiKey) {
        Update(Long version, AiProvider provider, String modelName, Boolean enabled, Set<String> scenes, Set<String> projects) {
            this(version, provider, modelName, enabled, scenes, projects, null, null, null, false);
        }
        @Override public String toString() { return "AI model configuration update (redacted)"; }
    }

    record Snapshot(Config publicConfig, String key, String sealed) {
        @Override public String toString() { return "AI model configuration snapshot (redacted)"; }
    }

    public Config read() { return snapshot().publicConfig(); }

    Snapshot snapshot() {
        var allowed = projectIds();
        try {
            return db.queryForObject("SELECT version,provider,model_name,enabled,scenes,projects,api_endpoint,thinking_mode,encrypted_api_key FROM ai_model_config WHERE id=1",
                (rs, n) -> {
                    var p = AiProvider.valueOf(rs.getString(2));
                    var url = endpoint(p, rs.getString(7));
                    var sealed = rs.getString(9);
                    var key = effectiveKey(p, url, sealed);
                    return new Snapshot(new Config(rs.getLong(1), p, rs.getString(3), rs.getBoolean(4), split(rs.getString(5)),
                        split(rs.getString(6)), environmentEnabled, validKey(key), allowed, true, providers(), url,
                        Thinking.valueOf(rs.getString(8)), endpointAllowed(p,url), sealed != null, cipher.writable()), key, sealed);
                });
        } catch (DataAccessException | IllegalArgumentException unavailable) {
            return new Snapshot(new Config(0, AiProvider.deepseek, "", false, Set.of(), Set.of(), environmentEnabled,
                false, allowed, false, providers(), AiProvider.deepseek.endpoint.toString(), Thinking.disabled, false,
                false, cipher.writable()), "", null);
        }
    }

    private List<ProviderOption> providers() {
        return Arrays.stream(AiProvider.values()).map(p -> new ProviderOption(p, p.label, p.models,
            validKey(keys.getOrDefault(p,"")), p.endpoint.toString())).toList();
    }

    private String effectiveKey(AiProvider provider, String url, String sealed) {
        if (sealed != null) return cipher.decrypt(sealed, scope(provider,url));
        return provider.endpoint.toString().equals(url) ? keys.getOrDefault(provider,"") : "";
    }

    private static String scope(AiProvider p, String url) { return "taskhub:model-key:v1\n" + p.name() + "\n" + url; }
    private static boolean validKey(String key) { return key != null && key.matches("[!-~]{1,512}"); }
    static boolean validModel(String name) { return name != null && name.matches("[A-Za-z0-9][A-Za-z0-9_./:-]{0,79}"); }

    private boolean endpointAllowed(AiProvider p, String url) {
        return p.endpoint.toString().equals(url) || (p == AiProvider.glm && url.equals("https://open.bigmodel.cn/api/coding/paas/v4/chat/completions"))
            || allowedEndpoints.contains(url);
    }

    static String endpoint(AiProvider p, String input) {
        if (input == null || input.isBlank()) return p.endpoint.toString();
        String value = input.strip();
        if (value.length() > 470) throw new IllegalArgumentException();
        URI u = URI.create(value);
        String host = u.getHost();
        if (!"https".equalsIgnoreCase(u.getScheme()) || host == null || u.getRawUserInfo() != null ||
                u.getRawQuery() != null || u.getRawFragment() != null || u.getPort() == 0 || u.getPort() > 65535 ||
                !host.matches("(?i)[a-z0-9][a-z0-9.-]*\\.[a-z][a-z0-9-]*") ||
                host.toLowerCase(Locale.ROOT).endsWith(".localhost") || host.toLowerCase(Locale.ROOT).endsWith(".local"))
            throw new IllegalArgumentException();
        String path = u.getRawPath().replaceAll("/+$","");
        if (!path.matches("(?:/[A-Za-z0-9_~-][A-Za-z0-9_.~-]*)*")) throw new IllegalArgumentException();
        return "https://" + host.toLowerCase(Locale.ROOT) + (u.getPort() == -1 || u.getPort() == 443 ? "" : ":" + u.getPort())
            + path + (path.endsWith("/chat/completions") ? "" : "/chat/completions");
    }

    private Set<String> projectIds() {
        try {
            return new TreeSet<>(db.queryForList("SELECT project_id FROM projects WHERE project_id IS NOT NULL", String.class));
        } catch (DataAccessException unavailable) {
            return Set.of();
        }
    }

    boolean valid(Update u) {
        var allowed = projectIds();
        if (u == null || u.version == null || u.version < 0 || u.enabled == null || u.scenes == null ||
            u.projects == null || u.provider == null || u.modelName == null ||
            (!u.modelName.isEmpty() && !validModel(u.modelName)) || u.scenes.size() > 3 || u.projects.size() > 24 ||
            u.scenes.stream().anyMatch(v -> v == null || !SCENES.contains(v)) ||
            u.projects.stream().anyMatch(v -> v == null || !v.matches("[A-Za-z0-9_-]{1,64}") || !allowed.contains(v))) return false;
        boolean newKey = u.apiKey != null && !u.apiKey.isEmpty();
        if (newKey && (!validKey(u.apiKey) || !cipher.writable() || Boolean.TRUE.equals(u.clearApiKey))) return false;
        try { endpoint(u.provider,u.apiEndpoint); }
        catch (IllegalArgumentException invalid) { return false; }
        return !u.enabled || (validModel(u.modelName) && !u.scenes.isEmpty() && !u.projects.isEmpty() && environmentEnabled);
    }

    int update(Update u) {
        var old = snapshot();
        var prior = old.publicConfig;
        if (!prior.available()) throw new org.springframework.dao.DataRetrievalFailureException("AI configuration unavailable");
        if (prior.version() != u.version) return 0;
        String url = endpoint(u.provider,u.apiEndpoint);
        boolean moved = prior.provider() != u.provider || !prior.apiEndpoint().equals(url);
        if (moved && (u.enabled || !u.scenes.isEmpty() || !u.projects.isEmpty())) return 0;
        String sealed = moved || Boolean.TRUE.equals(u.clearApiKey) ? null : old.sealed;
        if (u.apiKey != null && !u.apiKey.isEmpty()) sealed = cipher.encrypt(u.apiKey,scope(u.provider,url));
        if (u.enabled && (!endpointAllowed(u.provider,url) || !validKey(effectiveKey(u.provider,url,sealed))))
            throw new IllegalArgumentException("Model endpoint or credential unavailable");
        return db.update("UPDATE ai_model_config SET provider=?,model_name=?,enabled=?,scenes=?,projects=?,api_endpoint=?,"
                + "thinking_mode=?,encrypted_api_key=?,version=version+1 WHERE id=1 AND version=?",
            u.provider.name(),u.modelName,u.enabled,String.join(",",new TreeSet<>(u.scenes)),String.join(",",new TreeSet<>(u.projects)),
            url,(u.thinkingMode == null ? Thinking.disabled : u.thinkingMode).name(),sealed,u.version);
    }

    private static Set<String> split(String input) {
        var values = new TreeSet<String>();
        for (String value : input.split(",")) if (!value.isBlank()) values.add(value.strip());
        return Collections.unmodifiableSet(values);
    }
}
