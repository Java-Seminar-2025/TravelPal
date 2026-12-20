package com.travelpal.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Asks Google Gemini to write a short text (POST /v1beta/models/{model}:generateContent).
 *
 * It is only used when an API key is set and mock mode is off (GEMINI_API_KEY=..., API_MOCK=false).
 * Otherwise {@link #isEnabled()} is false and callers show a demo text instead, so the app and the tests work
 * without a key (e.g. for the professor).
 */
@Service
public class GeminiClient {

    private final RestClient http;
    private final String apiKey;
    private final String model;
    private final boolean mock;

    public GeminiClient(@Qualifier("geminiRestClient") RestClient http,
                        @Value("${travelpal.gemini.api-key:}") String apiKey,
                        @Value("${travelpal.gemini.model:gemini-3.5-flash-lite}") String model,
                        @Value("${travelpal.api.mock:true}") boolean mock) {
        this.http = http;
        this.apiKey = apiKey;
        this.model = model;
        this.mock = mock;
    }

    /** True when real Gemini calls are made (a key is set and mock mode is off). */
    public boolean isEnabled() {
        return !mock && apiKey != null && !apiKey.isBlank();
    }

    public String model() {
        return model;
    }

    /**
     * @param instructions how to write (the "system instruction": role, length, rules)
     * @param prompt       what to write about
     * @return the generated text, trimmed
     * @throws AiUnavailableException if Gemini can't be reached or returns no text
     */
    public String generate(String instructions, String prompt) {
        GenerateRequest request = new GenerateRequest(
                new Content(null, List.of(new Part(instructions))),
                List.of(new Content("user", List.of(new Part(prompt)))),
                new GenerationConfig(0.4, 1024));
        try {
            GenerateResponse response = http.post()
                    .uri("/v1beta/models/{model}:generateContent", model)
                    .header("x-goog-api-key", apiKey)   // a header, never in the URL, so it doesn't end up in logs
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(GenerateResponse.class);
            String text = textOf(response);
            if (text.isBlank()) {
                throw new AiUnavailableException("Gemini returned no text", null);
            }
            return text;
        } catch (RestClientException e) {
            throw new AiUnavailableException("Gemini request failed: " + e.getMessage(), e);
        }
    }

    private static String textOf(GenerateResponse response) {
        if (response == null || response.candidates() == null || response.candidates().isEmpty()) {
            return "";
        }
        Content content = response.candidates().get(0).content();
        if (content == null || content.parts() == null) {
            return "";
        }
        return content.parts().stream()
                .map(Part::text)
                .filter(Objects::nonNull)
                .collect(Collectors.joining())
                .trim();
    }

    // --- The JSON Gemini expects and returns (only the parts we use) ---

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record GenerateRequest(Content systemInstruction, List<Content> contents, GenerationConfig generationConfig) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Content(String role, List<Part> parts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Part(String text) {
    }

    record GenerationConfig(double temperature, int maxOutputTokens) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GenerateResponse(List<Candidate> candidates) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Candidate(Content content) {
    }
}
