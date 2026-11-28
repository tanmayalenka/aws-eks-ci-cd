package com.example.documentservice.document;

import java.time.Instant;
import java.util.UUID;

public final class DocumentDtos {
    private DocumentDtos() {}

    public record DocumentResponse(
            UUID id, String filename, String contentType,
            long sizeBytes, Instant uploadedAt, String uploadedBy) {

        public static DocumentResponse from(Document d) {
            return new DocumentResponse(
                    d.getId(), d.getFilename(), d.getContentType(),
                    d.getSizeBytes(), d.getUploadedAt(), d.getUploadedBy());
        }
    }
}