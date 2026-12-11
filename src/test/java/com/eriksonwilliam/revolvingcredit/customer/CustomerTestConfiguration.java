package com.eriksonwilliam.revolvingcredit.customer;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class CustomerTestConfiguration {

    @Bean
    ConsumerProbe consumerProbe() {
        return new ConsumerProbe();
    }

    @Bean
    PublicationFailureProbe publicationFailureProbe() {
        return new PublicationFailureProbe();
    }
}
