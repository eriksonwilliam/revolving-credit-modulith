package com.eriksonwilliam.revolvingcredit.customer;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Contrato público: um cliente foi cadastrado com sucesso.
 *
 * <p>Carrega só o identificador e metadados. Nome, e-mail e documento ficam fora
 * de propósito: o evento é serializado no registro de publicações e não deve
 * espalhar dados pessoais. Consumidores que precisarem deles devem consultar o
 * módulo dono quando houver uma API para isso.
 *
 * <p>Evolução: mudanças só aditivas. Uma mudança incompatível vira um novo
 * {@code version}, e consumidores devem tolerar versões que não conhecem.
 *
 * @param customerId identificador do cliente cadastrado
 * @param occurredAt instante do cadastro, em UTC
 * @param version versão do contrato
 */
public record CustomerRegistered(UUID customerId, Instant occurredAt, int version) {

    public static final int CURRENT_VERSION = 1;

    public CustomerRegistered {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public CustomerRegistered(UUID customerId, Instant occurredAt) {
        this(customerId, occurredAt, CURRENT_VERSION);
    }
}
