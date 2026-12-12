/**
 * Módulo Shared.
 *
 * <p>Tipos de valor puros usados por mais de um módulo de domínio, começando por
 * {@link com.eriksonwilliam.revolvingcredit.shared.Money}. É um módulo aberto
 * ({@code Type.OPEN}): não tem parte interna, todos os seus tipos são API. Quem
 * o usa declara {@code "shared"} em {@code allowedDependencies}.
 *
 * <p>Não entra aqui: classe utilitária, serviço, bean do Spring, repositório,
 * regra de negócio de um módulo ou dependência de outro módulo. O
 * {@code ModularityTests} impõe isso no build: só records e exceções, sem
 * subpacotes e dependendo apenas do JDK. Ver ADR-001.
 */
@ApplicationModule(displayName = "Shared", type = ApplicationModule.Type.OPEN)
package com.eriksonwilliam.revolvingcredit.shared;

import org.springframework.modulith.ApplicationModule;
