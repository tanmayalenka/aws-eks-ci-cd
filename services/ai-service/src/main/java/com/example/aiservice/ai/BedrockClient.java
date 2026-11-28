package com.example.aiservice.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

@Component
public class BedrockClient {

    private final BedrockRuntimeClient client;
    private final ObjectMapper mapper;
    private final String modelId;
    private final int maxTokens;
    private final double temperature;

    public BedrockClient(BedrockRuntimeClient client, ObjectMapper mapper,
                         @Value("${app.bedrock.model-id}") String modelId,
                         @Value("${app.bedrock.max-tokens}") int maxTokens,
                         @Value("${app.bedrock.temperature}") double temperature) {
        this.client = client;
        this.mapper = mapper;
        this.modelId = modelId;
        this.maxTokens = maxTokens;
        this.temperature = temperature;
    }

    public String invoke(String prompt) {
        try {
            ObjectNode payload = mapper.createObjectNode();
            payload.put("anthropic_version", "bedrock-2023-05-31");
            payload.put("max_tokens", maxTokens);
            payload.put("temperature", temperature);
            ArrayNode msgs = payload.putArray("messages");
            msgs.addObject().put("role", "user").put("content", prompt);

            InvokeModelResponse res = client.invokeModel(InvokeModelRequest.builder()
                    .modelId(modelId)
                    .contentType("application/json")
                    .accept("application/json")
                    .body(SdkBytes.fromString(payload.toString(), StandardCharsets.UTF_8))
                    .build());

            JsonNode root = mapper.readTree(res.body().asString(StandardCharsets.UTF_8));
            return root.path("content").path(0).path("text").asText("");
        } catch (Exception e) {
            throw new BedrockInvocationException("Bedrock invoke failed", e);
        }
    }

    public static class BedrockInvocationException extends RuntimeException {
        public BedrockInvocationException(String m, Throwable c) { super(m, c); }
    }
}