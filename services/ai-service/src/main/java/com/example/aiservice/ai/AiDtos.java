package com.example.aiservice.ai;

import java.time.Instant;
import java.util.UUID;

public final class AiDtos {
    private AiDtos() {}

    public record DocumentMeta(UUID id, String filename, String contentType,
                               long sizeBytes, Instant uploadedAt, String uploadedBy) {}

    public record SummarizeResponse(UUID documentId, String filename,
                                    String summary, String modelId, long elapsedMs) {}
}