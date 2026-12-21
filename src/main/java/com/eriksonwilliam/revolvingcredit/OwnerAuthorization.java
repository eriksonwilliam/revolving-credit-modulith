package com.eriksonwilliam.revolvingcredit;

import java.util.UUID;

/**
 * Porta de autorização por dono, implementada pelo módulo {@code customer}.
 *
 * <p>Os adaptadores de entrada dos módulos consultam esta porta antes de
 * executar operações sobre um cliente. Cliente inexistente e cliente de outro
 * dono produzem o mesmo resultado ({@code false}), para que a recusa não revele
 * existência. Fica no pacote raiz porque não pertence a nenhum módulo.
 */
public interface OwnerAuthorization {

    /**
     * @param customerId cliente consultado
     * @param ownerSubject {@code sub} do token autenticado
     * @return {@code true} somente se o cliente existe e pertence ao sujeito
     */
    boolean owns(UUID customerId, String ownerSubject);
}
