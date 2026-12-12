package com.eriksonwilliam.revolvingcredit.creditline.domain;

import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Agregado raiz da linha de crédito de um cliente.
 *
 * <p>O cliente é referenciado só pelo identificador publicado no evento do
 * {@code customer}: este módulo não conhece o agregado {@code Customer}.
 *
 * <p>Invariantes:
 * <ul>
 *   <li>identificador, cliente, situação, datas e versão sempre presentes;</li>
 *   <li>linha {@code PENDING} não tem limite nem data de aprovação;</li>
 *   <li>linha {@code APPROVED} tem limite maior que zero e data de aprovação;</li>
 *   <li>a aprovação acontece uma única vez;</li>
 *   <li>{@code updatedAt} nunca é anterior a {@code createdAt} e nunca retrocede.</li>
 * </ul>
 *
 * <p>O valor do limite vem de quem chama {@link #approve}: a política de crédito
 * que decide esse valor está fora do escopo deste módulo (ver ADR-001).
 *
 * <p>{@code version} é o token de controle de concorrência otimista: o
 * repositório só grava se a versão lida ainda for a do banco.
 *
 * <p>Igualdade pelo identificador.
 */
public final class CreditLine {

    private final CreditLineId id;
    private final UUID customerId;
    private CreditLineStatus status;
    private Money approvedLimit;
    private final Instant createdAt;
    private Instant updatedAt;
    private Instant approvedAt;
    private final long version;
    private final List<Object> domainEvents = new ArrayList<>();

    private CreditLine(CreditLineId id, UUID customerId, CreditLineStatus status, Money approvedLimit,
            Instant createdAt, Instant updatedAt, Instant approvedAt, long version) {
        this.id = Objects.requireNonNull(id, "id");
        if (customerId == null) {
            throw new InvalidCreditLineDataException("customerId", "obrigatório");
        }
        this.customerId = customerId;
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (updatedAt.isBefore(createdAt)) {
            throw new InvalidCreditLineDataException("updatedAt", "não pode ser anterior a createdAt");
        }
        if (version < 0) {
            throw new InvalidCreditLineDataException("version", "não pode ser negativa");
        }
        if (status == CreditLineStatus.PENDING) {
            if (approvedLimit != null || approvedAt != null) {
                throw new InvalidCreditLineDataException("approvedLimit", "só existe em linha aprovada");
            }
        } else {
            if (approvedLimit == null || approvedAt == null) {
                throw new InvalidCreditLineDataException("approvedLimit", "obrigatório em linha aprovada");
            }
            ensurePositive(approvedLimit);
            if (approvedAt.isBefore(createdAt)) {
                throw new InvalidCreditLineDataException("approvedAt", "não pode ser anterior a createdAt");
            }
        }
        this.approvedLimit = approvedLimit;
        this.approvedAt = approvedAt;
        this.version = version;
    }

    /** Abre uma linha pendente para o cliente. Não registra evento: nada foi decidido ainda. */
    public static CreditLine open(CreditLineId id, UUID customerId, Instant now) {
        return new CreditLine(id, customerId, CreditLineStatus.PENDING, null, now, now, null, 0);
    }

    /** Reconstrói uma linha já persistida, sem registrar eventos. */
    public static CreditLine restore(CreditLineId id, UUID customerId, CreditLineStatus status, Money approvedLimit,
            Instant createdAt, Instant updatedAt, Instant approvedAt, long version) {
        return new CreditLine(id, customerId, status, approvedLimit, createdAt, updatedAt, approvedAt, version);
    }

    /**
     * Aprova o limite informado e registra {@link CreditLimitApproved}.
     *
     * @throws CreditLineStateException se a linha já foi aprovada
     * @throws InvalidCreditLineDataException se o limite não for maior que zero
     */
    public void approve(Money limit, Instant now) {
        Objects.requireNonNull(limit, "limit");
        Objects.requireNonNull(now, "now");
        if (status != CreditLineStatus.PENDING) {
            throw new CreditLineStateException("Limite já aprovado para esta linha de crédito");
        }
        ensurePositive(limit);
        if (now.isBefore(updatedAt)) {
            throw new InvalidCreditLineDataException("updatedAt", "não pode retroceder");
        }
        status = CreditLineStatus.APPROVED;
        approvedLimit = limit;
        approvedAt = now;
        updatedAt = now;
        domainEvents.add(new CreditLimitApproved(id.value(), customerId, limit, now));
    }

    /** Entrega os eventos registrados desde a última chamada e os esquece. */
    public List<Object> pullDomainEvents() {
        var events = List.copyOf(domainEvents);
        domainEvents.clear();
        return events;
    }

    private static void ensurePositive(Money limit) {
        if (!limit.isPositive()) {
            throw new InvalidCreditLineDataException("approvedLimit", "deve ser maior que zero");
        }
    }

    public CreditLineId id() {
        return id;
    }

    public UUID customerId() {
        return customerId;
    }

    public CreditLineStatus status() {
        return status;
    }

    public Optional<Money> approvedLimit() {
        return Optional.ofNullable(approvedLimit);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public Optional<Instant> approvedAt() {
        return Optional.ofNullable(approvedAt);
    }

    public long version() {
        return version;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CreditLine that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "CreditLine[id=%s, status=%s]".formatted(id.value(), status);
    }
}
