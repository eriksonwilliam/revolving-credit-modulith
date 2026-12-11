/**
 * Módulo Billing.
 *
 * <p>Fechamento de ciclo, cálculo de encargos e emissão de fatura.
 *
 * <p>Nenhuma dependência de outro módulo é permitida até que uma fase a declare
 * explicitamente em {@code allowedDependencies}.
 */
@ApplicationModule(displayName = "Billing", allowedDependencies = {})
package com.eriksonwilliam.revolvingcredit.billing;

import org.springframework.modulith.ApplicationModule;
