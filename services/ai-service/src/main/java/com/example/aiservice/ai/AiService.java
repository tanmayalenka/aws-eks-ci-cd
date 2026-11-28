package com.example.aiservice.ai;

import com.example.aiservice.ai.AiDtos.DocumentMeta;
import com.example.aiservice.ai.AiDtos.SummarizeResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class AiService {

    private final RestClient documentClient;
    private final BedrockClient bedrock;

    public AiService(RestClient documentClient, BedrockClient bedrock) {
        this.documentClient = documentClient;
        this.bedrock = bedrock;
    }

    public SummarizeResponse summarize(UUID documentId) {
        long start = System.currentTimeMillis();

        DocumentMeta meta = documentClient.get()
                .uri("/api/v1/documents/{id}", documentId)
                .retrieve()
                .body(DocumentMeta.class);

        byte[] content = documentClient.get()
                .uri("/api/v1/documents/{id}/content", documentId)
                .retrieve()
                .body(byte[].class);

        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("Document content empty: " + documentId);
        }

        String text = new String(content, StandardCharsets.UTF_8);
        String prompt = """
                Summarize the following document in 5 sentences or less.
                Return plain text, no markdown, no preamble.

                ---
                %s
                ---
                """.formatted(text.length() > 60_000 ? text.substring(0, 60_000) : text);

        String summary = bedrock.invoke(prompt);
        long elapsed = System.currentTimeMillis() - start;

        return new SummarizeResponse(documentId, meta.filename(), summary,
                "bedrock", elapsed);
    }
}