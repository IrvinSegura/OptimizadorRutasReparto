package com.irvinsegura.routeplanner.identity.infrastructure.config;

import com.irvinsegura.routeplanner.identity.application.TermsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The version of the terms of service and privacy notice users accept. Raising it asks everyone to accept again.
 */
@Configuration(proxyBeanMethods = false)
class TermsConfiguration {

    @Bean
    TermsService.Settings termsSettings(@Value("${routeplanner.legal.terms-version}") String version) {
        return new TermsService.Settings(version);
    }
}
