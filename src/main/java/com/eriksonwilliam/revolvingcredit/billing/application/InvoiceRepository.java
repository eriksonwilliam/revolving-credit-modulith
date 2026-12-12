package com.eriksonwilliam.revolvingcredit.billing.application;

import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência do agregado. Só as operações que os casos de uso usam. */
public interface InvoiceRepository {

    /**
     * Reserva o ciclo (cliente, corte) para a fatura gravando o cabeçalho, se o
     * ciclo ainda não tiver fatura. Com um fechamento concorrente do mesmo ciclo
     * em andamento, espera ele terminar.
     *
     * @return {@code true} se reservou; {@code false} se o ciclo já tem fatura
     */
    boolean claimCycle(InvoiceId id, UUID customerId, Instant cycleEnd, Instant closedAt);

    /** Grava total e compras de uma fatura cujo ciclo foi reservado por {@link #claimCycle}. */
    void complete(Invoice invoice);

    Optional<Invoice> findByCycle(UUID customerId, Instant cycleEnd);
}
