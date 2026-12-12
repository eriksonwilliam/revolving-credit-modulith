package com.eriksonwilliam.revolvingcredit.billing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class BillingTestConfiguration {

    @Bean
    InvoiceClosedProbe invoiceClosedProbe() {
        return new InvoiceClosedProbe();
    }
}
