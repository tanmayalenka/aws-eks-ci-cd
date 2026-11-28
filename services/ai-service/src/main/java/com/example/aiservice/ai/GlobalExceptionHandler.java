package com.example.aiservice.ai;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(HttpClientErrorException.NotFound.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> notFound(HttpClientErrorException.NotFound ex) {
        return Map.of("error", "Document not found upstream");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> badRequest(IllegalArgumentException ex) {
        return Map.of("error", ex.getMessage());
    }

    @ExceptionHandler(BedrockClient.BedrockInvocationException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public Map<String, String> bedrock(BedrockClient.BedrockInvocationException ex) {
        return Map.of("error", "Model invocation failed");
    }
}