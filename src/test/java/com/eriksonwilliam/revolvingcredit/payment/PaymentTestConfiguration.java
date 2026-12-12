package com.eriksonwilliam.revolvingcredit.payment;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class PaymentTestConfiguration {

    @Bean
    PaymentAppliedProbe paymentAppliedProbe() {
        return new PaymentAppliedProbe();
    }
}
