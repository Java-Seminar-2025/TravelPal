package com.travelpal.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * HTTP client for the Wikimedia Commons API (free photos with open licenses, no API key).
 * Usage policy: identify the app in the User-Agent. https://foundation.wikimedia.org/wiki/Policy:User-Agent_policy
 */
@Configuration
public class WikimediaConfig {

    @Bean
    RestClient wikimediaRestClient() {
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(5));
        timeouts.setReadTimeout(Duration.ofSeconds(10));

        return RestClient.builder()
                .baseUrl("https://commons.wikimedia.org")
                .defaultHeader(HttpHeaders.USER_AGENT, "TravelPal/0.1 (university student project)")
                .requestFactory(timeouts)
                .build();
    }
}
