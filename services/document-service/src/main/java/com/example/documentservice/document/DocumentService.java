package com.example.documentservice.document;

import com.example.documentservice.document.DocumentDtos.DocumentResponse;
import jakarta.transaction.Transactional;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

@Service
public class DocumentService {

    private final S3Client s3;
    private final DocumentRepository repo;
    private final String bucket;
    private final String prefix;

    public DocumentService(S3Client s3, DocumentRepository repo,
                           @Value("${app.s3.bucket}") String bucket,
                           @Value("${app.s3.prefix}") String prefix) {
        this.s3 = s3;
        this.repo = repo;
        this.bucket = bucket;
        this.prefix = prefix;
    }

    @Transactional
    public DocumentResponse upload(MultipartFile file, String uploadedBy) throws IOException {
        UUID id = UUID.randomUUID();
        String key = prefix + id + "/" + sanitize(file.getOriginalFilename());

        s3.putObject(PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(key)
                        .contentType(file.getContentType())
                        .build(),
                RequestBody.fromInputStream(file.getInputStream(), file.getSize()));

        Document d = new Document();
        d.setId(id);
        d.setFilename(file.getOriginalFilename());
        d.setS3Key(key);
        d.setContentType(file.getContentType() == null ? "application/octet-stream" : file.getContentType());
        d.setSizeBytes(file.getSize());
        d.setUploadedAt(Instant.now());
        d.setUploadedBy(uploadedBy);
        repo.save(d);
        return DocumentResponse.from(d);
    }

    public DocumentResponse get(UUID id) {
        return repo.findById(id).map(DocumentResponse::from)
                .orElseThrow(() -> new DocumentNotFoundException(id));
    }

    public List<DocumentResponse> list() {
        return repo.findAll().stream().map(DocumentResponse::from).toList();
    }

    public byte[] download(UUID id) {
        Document d = repo.findById(id).orElseThrow(() -> new DocumentNotFoundException(id));
        return s3.getObjectAsBytes(GetObjectRequest.builder()
                .bucket(bucket).key(d.getS3Key()).build()).asByteArray();
    }

    @Transactional
    public void delete(UUID id) {
        Document d = repo.findById(id).orElseThrow(() -> new DocumentNotFoundException(id));
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(d.getS3Key()).build());
        repo.delete(d);
    }

    private static String sanitize(String name) {
        return name == null ? "unnamed" : name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    public static class DocumentNotFoundException extends RuntimeException {
        public DocumentNotFoundException(UUID id) { super("Document not found: " + id); }
    }
}