package com.taskhub.ai.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;

public interface TaskHubModelGateway {
    Optional<JsonNode> complete(String scene, String projectId, String instruction, JsonNode input);
}
