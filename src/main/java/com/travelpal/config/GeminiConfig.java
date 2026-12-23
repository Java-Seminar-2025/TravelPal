package com.travelpal.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * HTTP client for the Google Gemini API (https://ai.google.dev/gemini-api/docs).
 * The API key and model are settings (travelpal.gemini.*), see application.properties.
 */
@Configuration
public class GeminiConfig {

    @Bean
    RestClient geminiRestClient() {
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(5));
        timeouts.setReadTimeout(Duration.ofSeconds(30));   // writing a few sentences usually takes 1-5 s

        return RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .requestFactory(timeouts)
                .build();
    }
}
