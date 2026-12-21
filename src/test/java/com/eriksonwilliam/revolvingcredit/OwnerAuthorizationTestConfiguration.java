package com.eriksonwilliam.revolvingcredit;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Dublê de {@link OwnerAuthorization} para testes de módulo standalone, que não
 * carregam o bean real do módulo {@code customer}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class OwnerAuthorizationTestConfiguration {

    @Bean
    OwnerAuthorization ownerAuthorization() {
        return (customerId, ownerSubject) -> true;
    }
}
