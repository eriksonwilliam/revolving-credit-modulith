package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.payment.application.FindPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.InvoicePaymentRepository;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceRepository;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RejectedEventRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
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
    JdbcInvoicePaymentRepository invoicePaymentRepository(JdbcClient jdbc) {
        return new JdbcInvoicePaymentRepository(jdbc);
    }

    @Bean
    JdbcRejectedEventRepository paymentRejectedEventRepository(JdbcClient jdbc) {
        return new JdbcRejectedEventRepository(jdbc);
    }

    @Bean
    RegisterPayableInvoice registerPayableInvoice(PayableInvoiceRepository repository,
            RejectedEventRepository rejections) {
        return new RegisterPayableInvoice(repository, rejections, CLOCK);
    }

    @Bean
    PayInvoice payInvoice(InvoicePaymentRepository payments, PayableInvoiceRepository invoices,
            AccountPayments accountPayments, ApplicationEventPublisher events) {
        return new PayInvoice(payments, invoices, UUID::randomUUID, accountPayments, events, CLOCK);
    }

    @Bean
    FindPayableInvoice findPayableInvoice(PayableInvoiceRepository repository) {
        return new FindPayableInvoice(repository);
    }

    @Bean
    InvoiceClosedListener invoiceClosedListener(RegisterPayableInvoice registerPayableInvoice,
            MeterRegistry meters) {
        return new InvoiceClosedListener(registerPayableInvoice, meters);
    }
}
