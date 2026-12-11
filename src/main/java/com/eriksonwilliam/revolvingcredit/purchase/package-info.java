/**
 * Módulo Purchase.
 *
 * <p>Autorização e registro de compras contra o limite disponível.
 *
 * <p>Nenhuma dependência de outro módulo é permitida até que uma fase a declare
 * explicitamente em {@code allowedDependencies}.
 */
@ApplicationModule(displayName = "Purchase", allowedDependencies = {})
package com.eriksonwilliam.revolvingcredit.purchase;

import org.springframework.modulith.ApplicationModule;
