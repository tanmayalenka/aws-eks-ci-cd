package com.example.documentservice.config;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
public class AwsConfig {

    @Value("${AWS_REGION:us-east-1}")
    private String region;

    // Optional override for LocalStack in local dev
    @Value("${AWS_ENDPOINT_OVERRIDE:}")
    private String endpointOverride;

    @Bean
    public S3Client s3Client() {
        var builder = S3Client.builder()
                .region(Region.of(region))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(!endpointOverride.isBlank())
                        .build());
        if (!endpointOverride.isBlank()) {
            builder.endpointOverride(URI.create(endpointOverride));
        }
        // DefaultCredentialsProvider → IRSA web-identity, env, profile, IMDS — in that order.
        return builder.build();
    }
}