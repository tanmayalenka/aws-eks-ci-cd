package com.example.aiservice.ai;

import com.example.aiservice.ai.AiDtos.SummarizeResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/ai")
public class AiController {

    private final AiService service;

    public AiController(AiService service) {
        this.service = service;
    }

    @PostMapping("/summarize/{documentId}")
    public SummarizeResponse summarize(@PathVariable UUID documentId) {
        return service.summarize(documentId);
    }
}