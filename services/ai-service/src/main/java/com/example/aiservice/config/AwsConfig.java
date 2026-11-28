package com.example.aiservice.config;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

@Configuration
public class AwsConfig {

    @Value("${AWS_REGION:us-east-1}")
    private String region;

    @Value("${AWS_ENDPOINT_OVERRIDE:}")
    private String endpointOverride;

    @Bean
    public BedrockRuntimeClient bedrockRuntimeClient() {
        var builder = BedrockRuntimeClient.builder().region(Region.of(region));
        if (!endpointOverride.isBlank()) {
            builder.endpointOverride(URI.create(endpointOverride));
        }
        return builder.build();
    }
}