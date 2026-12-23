package com.travelpal.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Plain unit test: Gemini is replaced by a fake server, so no internet and no API key are needed. */
class GeminiClientTest {

    private MockRestServiceServer gemini;
    private GeminiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://gemini.test");
        gemini = MockRestServiceServer.bindTo(builder).build();
        client = new GeminiClient(builder.build(), "test-key", "gemini-3.5-flash-lite", false);
    }

    @Test
    void sendsInstructionsAndPromptWithTheKeyInAHeader_andReadsTheText() {
        gemini.expect(requestTo("https://gemini.test/v1beta/models/gemini-3.5-flash-lite:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-key"))
                .andExpect(jsonPath("$.systemInstruction.parts[0].text").value("Be a tour guide."))
                .andExpect(jsonPath("$.contents[0].role").value("user"))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value("Place: Ponte Vecchio"))
                .andRespond(withSuccess("""
                        {"candidates":[{"content":{"role":"model","parts":[
                          {"text":"The Ponte Vecchio is a medieval bridge. "},{"text":"Shops line both sides."}]},
                          "finishReason":"STOP"}],"usageMetadata":{"totalTokenCount":42}}""", MediaType.APPLICATION_JSON));

        String text = client.generate("Be a tour guide.", "Place: Ponte Vecchio");

        assertThat(text).isEqualTo("The Ponte Vecchio is a medieval bridge. Shops line both sides.");
        gemini.verify();
    }

    @Test
    void serverErrorBecomesAiUnavailable() {
        gemini.expect(requestTo("https://gemini.test/v1beta/models/gemini-3.5-flash-lite:generateContent"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.generate("x", "y")).isInstanceOf(AiUnavailableException.class);
    }

    @Test
    void answerWithoutTextBecomesAiUnavailable() {
        gemini.expect(requestTo("https://gemini.test/v1beta/models/gemini-3.5-flash-lite:generateContent"))
                .andRespond(withSuccess("{\"candidates\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.generate("x", "y")).isInstanceOf(AiUnavailableException.class);
    }

    @Test
    void onlyEnabledWithAKeyAndMockModeOff() {
        RestClient http = RestClient.builder().build();
        assertThat(new GeminiClient(http, "key", "m", false).isEnabled()).isTrue();
        assertThat(new GeminiClient(http, "key", "m", true).isEnabled()).isFalse();    // API_MOCK=true
        assertThat(new GeminiClient(http, "", "m", false).isEnabled()).isFalse();      // no key
    }
}
