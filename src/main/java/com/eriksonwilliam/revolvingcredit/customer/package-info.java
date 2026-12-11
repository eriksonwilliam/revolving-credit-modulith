/**
 * Módulo Customer.
 *
 * <p>Identidade e dados cadastrais do titular do crédito. É dono do agregado
 * {@code Customer} e da tabela {@code customer}; nenhum outro módulo acessa essa
 * tabela ou as classes internas deste módulo.
 *
 * <p>API publicada: somente o pacote raiz do módulo, que contém o evento
 * {@link com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered}. Os
 * subpacotes {@code domain}, {@code application} e {@code infrastructure} são
 * internos.
 *
 * <p>Nenhuma dependência de outro módulo é permitida até que uma fase a declare
 * explicitamente em {@code allowedDependencies}.
 */
@ApplicationModule(displayName = "Customer", allowedDependencies = {})
package com.eriksonwilliam.revolvingcredit.customer;

import org.springframework.modulith.ApplicationModule;
