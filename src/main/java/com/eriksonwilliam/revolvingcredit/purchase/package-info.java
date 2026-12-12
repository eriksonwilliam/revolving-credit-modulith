/**
 * Módulo Purchase.
 *
 * <p>Autorização e registro de compras contra o limite disponível. É dono da
 * tabela {@code purchase}; nenhum outro módulo a acessa.
 *
 * <p>Usa só a API pública do {@code account} (a porta {@code AccountLimits}):
 * a reserva de limite e o registro da compra acontecem na mesma transação.
 * Ainda não publica API própria: todos os subpacotes são internos.
 * {@code shared} é declarado porque o Spring Modulith exige listar também
 * módulos abertos quando a lista é explícita.
 */
@ApplicationModule(displayName = "Purchase", allowedDependencies = {"account", "shared"})
package com.eriksonwilliam.revolvingcredit.purchase;

import org.springframework.modulith.ApplicationModule;
