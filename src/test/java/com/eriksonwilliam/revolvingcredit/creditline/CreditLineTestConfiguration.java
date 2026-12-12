package com.eriksonwilliam.revolvingcredit.creditline;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class CreditLineTestConfiguration {

    @Bean
    ApprovedLimitProbe approvedLimitProbe() {
        return new ApprovedLimitProbe();
    }
}
