package com.eriksonwilliam.revolvingcredit.billing.domain;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Agregado raiz da fatura de um ciclo.
 *
 * <p>Invariantes:
 * <ul>
 *   <li>o ciclo é identificado por cliente e corte; o corte é exclusivo e não é posterior ao fechamento;</li>
 *   <li>toda compra é anterior ao corte e aparece uma única vez;</li>
 *   <li>o total é a soma das compras, na moeda da fatura; zero se não houver compras.</li>
 * </ul>
 *
 * <p>O total é só soma: não há juros, multa, tarifa nem encargo nesta versão.
 *
 * <p>Igualdade pelo identificador.
 */
public final class Invoice {

    private final InvoiceId id;
    private final UUID customerId;
    private final Instant cycleEnd;
    private final Money total;
    private final List<InvoiceLine> lines;
    private final Instant closedAt;
    private final List<Object> domainEvents = new ArrayList<>();

    private Invoice(InvoiceId id, UUID customerId, Instant cycleEnd, Currency currency, List<InvoiceLine> lines,
            Instant closedAt) {
        this.id = Objects.requireNonNull(id, "id");
        if (customerId == null) {
            throw new InvalidInvoiceDataException("customerId", "obrigatório");
        }
        this.customerId = customerId;
        this.cycleEnd = Objects.requireNonNull(cycleEnd, "cycleEnd");
        Objects.requireNonNull(currency, "currency");
        this.lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        this.closedAt = Objects.requireNonNull(closedAt, "closedAt");
        if (cycleEnd.isAfter(closedAt)) {
            throw new InvalidInvoiceDataException("cycleEnd", "não pode ser posterior ao fechamento");
        }
        var purchases = new HashSet<UUID>();
        var sum = Money.zero(currency);
        for (var line : this.lines) {
            if (!line.purchasedAt().isBefore(cycleEnd)) {
                throw new InvalidInvoiceDataException("lines", "compra não é anterior ao corte");
            }
            if (!purchases.add(line.purchaseId())) {
                throw new InvalidInvoiceDataException("lines", "compra repetida");
            }
            sum = sum.plus(line.amount());
        }
        this.total = sum;
    }

    /** Fecha a fatura e registra {@link InvoiceClosed}. */
    public static Invoice close(InvoiceId id, UUID customerId, Instant cycleEnd, Currency currency,
            List<InvoiceLine> lines, Instant now) {
        var invoice = new Invoice(id, customerId, cycleEnd, currency, lines, now);
        invoice.domainEvents.add(new InvoiceClosed(id.value(), customerId, cycleEnd, invoice.total,
                invoice.lines.size(), now));
        return invoice;
    }

    /** Reconstrói uma fatura já fechada, sem registrar evento. */
    public static Invoice restore(InvoiceId id, UUID customerId, Instant cycleEnd, Currency currency,
            List<InvoiceLine> lines, Instant closedAt) {
        return new Invoice(id, customerId, cycleEnd, currency, lines, closedAt);
    }

    /** Entrega os eventos registrados desde a última chamada e os esquece. */
    public List<Object> pullDomainEvents() {
        var events = List.copyOf(domainEvents);
        domainEvents.clear();
        return events;
    }

    public InvoiceId id() {
        return id;
    }

    public UUID customerId() {
        return customerId;
    }

    public Instant cycleEnd() {
        return cycleEnd;
    }

    public Money total() {
        return total;
    }

    public List<InvoiceLine> lines() {
        return lines;
    }

    public int purchaseCount() {
        return lines.size();
    }

    public Instant closedAt() {
        return closedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Invoice that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Invoice[id=%s]".formatted(id.value());
    }
}
