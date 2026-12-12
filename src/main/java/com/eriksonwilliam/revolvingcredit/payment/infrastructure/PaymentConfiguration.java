package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceRepository;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Liga os casos de uso às implementações de infraestrutura. */
@Configuration(proxyBeanMethods = false)
class PaymentConfiguration {

    // TIMESTAMPTZ guarda microssegundos; relógio na mesma precisão evita que o
    // instante lido do banco difira do gravado.
    private static final Clock CLOCK = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    @Bean
    JdbcPayableInvoiceRepository payableInvoiceRepository(JdbcClient jdbc) {
        return new JdbcPayableInvoiceRepository(jdbc);
    }

    @Bean
    RegisterPayableInvoice registerPayableInvoice(PayableInvoiceRepository repository) {
        return new RegisterPayableInvoice(repository, CLOCK);
    }

    @Bean
    InvoiceClosedListener invoiceClosedListener(RegisterPayableInvoice registerPayableInvoice) {
        return new InvoiceClosedListener(registerPayableInvoice);
    }
}
