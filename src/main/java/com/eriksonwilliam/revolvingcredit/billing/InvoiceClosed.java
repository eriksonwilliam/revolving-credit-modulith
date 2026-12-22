package com.eriksonwilliam.revolvingcredit.billing;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

/**
 * Contrato público: a fatura de um ciclo foi fechada.
 *
 * <p>Registrado na mesma transação do fechamento e externalizado após o commit.
 * Não carrega as compras nem dados pessoais: quem precisar dos itens consulta
 * o dono, numa fase futura.
 *
 * <p>Evolução: mudanças só aditivas. Uma mudança incompatível vira um novo
 * {@code version}, e consumidores devem recusar versões que não conhecem.
 *
 * @param invoiceId identificador da fatura; chave de idempotência dos consumidores
 * @param customerId identificador do cliente
 * @param cycleEnd corte do ciclo, exclusivo, em UTC
 * @param total soma das compras do ciclo; zero numa fatura vazia
 * @param purchaseCount quantidade de compras na fatura
 * @param occurredAt instante do fechamento, em UTC
 * @param version versão do contrato
 */
@Externalized("invoice-closed.v1::#{#this.invoiceId().toString()}")
public record InvoiceClosed(UUID invoiceId, UUID customerId, Instant cycleEnd, Money total, int purchaseCount,
        Instant occurredAt, int version) {

    public static final int CURRENT_VERSION = 1;

    public InvoiceClosed {
        Objects.requireNonNull(invoiceId, "invoiceId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(cycleEnd, "cycleEnd");
        Objects.requireNonNull(total, "total");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public InvoiceClosed(UUID invoiceId, UUID customerId, Instant cycleEnd, Money total, int purchaseCount,
            Instant occurredAt) {
        this(invoiceId, customerId, cycleEnd, total, purchaseCount, occurredAt, CURRENT_VERSION);
    }
}
