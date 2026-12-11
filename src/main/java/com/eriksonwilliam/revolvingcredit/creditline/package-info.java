/**
 * Módulo Credit Line.
 *
 * <p>Concessão do limite de crédito do titular. É dono do agregado
 * {@code CreditLine} e da tabela {@code credit_line}; nenhum outro módulo acessa
 * essa tabela ou as classes internas deste módulo.
 *
 * <p>API publicada: somente o pacote raiz do módulo, que contém o evento
 * {@link com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved}. Os
 * subpacotes {@code domain}, {@code application} e {@code infrastructure} são
 * internos.
 *
 * <p>Depende só da API pública do {@code customer} (o evento
 * {@code CustomerRegistered}), consumida pelo adapter de entrada em
 * {@code infrastructure}. Domínio e aplicação não conhecem o {@code customer}.
 *
 * <p>{@code shared} aparece na lista porque o Spring Modulith exige declarar
 * também módulos abertos quando {@code allowedDependencies} é explícito; entre
 * os módulos de domínio, a única dependência é {@code customer}.
 */
@ApplicationModule(displayName = "Credit Line", allowedDependencies = {"customer", "shared"})
package com.eriksonwilliam.revolvingcredit.creditline;

import org.springframework.modulith.ApplicationModule;
