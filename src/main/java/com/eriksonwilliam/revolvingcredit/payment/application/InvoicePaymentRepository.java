package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.InvoicePayment;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência dos pagamentos. */
public interface InvoicePaymentRepository {

    /**
     * Grava o pagamento se a chave de idempotência ainda não foi usada. Com um
     * pagamento concorrente da mesma chave em andamento, espera ele terminar.
     *
     * @return {@code true} se gravou; {@code false} se a chave já tem pagamento
     */
    boolean claimKey(InvoicePayment payment);

    Optional<InvoicePayment> findByKey(UUID idempotencyKey);
}
