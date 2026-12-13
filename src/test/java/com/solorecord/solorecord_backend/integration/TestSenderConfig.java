package com.solorecord.solorecord_backend.integration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Swaps the real email sender for the capturing one in every test that loads the application. */
@Configuration
public class TestSenderConfig {

    @Bean
    @Primary
    public CapturingSender capturingSender() {
        return new CapturingSender();
    }
}
