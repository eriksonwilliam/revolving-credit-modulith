package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import java.time.Clock;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: registrar a fatura a pagar a partir do fechamento.
 *
 * <p>Valida a entrada antes de gravar: versão de contrato conhecida, valor não
 * negativo e campos obrigatórios. Entrada inválida lança exceção e não grava
 * nada.
 *
 * <p>Idempotente pelo id da fatura: o evento é entregue <em>pelo menos uma
 * vez</em>, e uma reentrega não duplica o registro nem altera o valor gravado.
 */
public class RegisterPayableInvoice {

    /** Única versão de {@code InvoiceClosed} que este módulo sabe interpretar. */
    static final int SUPPORTED_EVENT_VERSION = 1;

    private final PayableInvoiceRepository repository;
    private final Clock clock;

    public RegisterPayableInvoice(PayableInvoiceRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * @return {@code true} se registrou; {@code false} se a fatura já estava registrada
     * @throws UnsupportedEventVersionException se a versão do evento não for conhecida
     * @throws com.eriksonwilliam.revolvingcredit.payment.domain.InvalidPayableInvoiceException se o valor
     *         for negativo ou faltar identificador
     */
    @Transactional
    public boolean execute(RegisterPayableInvoiceCommand command) {
        if (command.eventVersion() != SUPPORTED_EVENT_VERSION) {
            throw new UnsupportedEventVersionException(command.eventVersion());
        }
        return repository.addIfAbsent(new PayableInvoice(command.invoiceId(), command.customerId(),
                command.cycleEnd(), command.total(), command.purchaseCount(), command.closedAt(), clock.instant()));
    }
}
