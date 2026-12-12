package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.InvalidPayableInvoiceException;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import java.time.Clock;
import java.util.Objects;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: registrar a fatura a pagar a partir do fechamento.
 *
 * <p>Valida a entrada antes de gravar: versão de contrato conhecida, valor não
 * negativo e campos obrigatórios. Entrada inválida não grava a fatura: a recusa
 * é guardada no registro auditável de eventos recusados e o caso de uso termina
 * sem exceção, para que a publicação conclua em vez de falhar para sempre.
 *
 * <p>Idempotente pelo id da fatura: o evento é entregue <em>pelo menos uma
 * vez</em>, e uma reentrega não duplica o registro nem altera o valor gravado.
 */
public class RegisterPayableInvoice {

    /** Resultado do registro. */
    public enum Outcome {
        REGISTERED,
        ALREADY_REGISTERED,
        REJECTED
    }

    /** Única versão de {@code InvoiceClosed} que este módulo sabe interpretar. */
    static final int SUPPORTED_EVENT_VERSION = 1;

    public static final String EVENT_TYPE = "InvoiceClosed";

    private final PayableInvoiceRepository repository;
    private final RejectedEventRepository rejections;
    private final Clock clock;

    public RegisterPayableInvoice(PayableInvoiceRepository repository, RejectedEventRepository rejections,
            Clock clock) {
        this.repository = repository;
        this.rejections = rejections;
        this.clock = clock;
    }

    @Transactional
    public Outcome execute(RegisterPayableInvoiceCommand command) {
        Objects.requireNonNull(command.invoiceId(), "invoiceId");
        var now = clock.instant();
        PayableInvoice invoice;
        try {
            if (command.eventVersion() != SUPPORTED_EVENT_VERSION) {
                throw new UnsupportedEventVersionException(command.eventVersion());
            }
            invoice = PayableInvoice.register(command.invoiceId(), command.customerId(), command.cycleEnd(),
                    command.total(), command.purchaseCount(), command.closedAt(), now);
        } catch (UnsupportedEventVersionException | InvalidPayableInvoiceException invalid) {
            rejections.record(new RejectedEvent(EVENT_TYPE, command.invoiceId(), invalid.getMessage(), now));
            return Outcome.REJECTED;
        }
        return repository.addIfAbsent(invoice) ? Outcome.REGISTERED : Outcome.ALREADY_REGISTERED;
    }
}
