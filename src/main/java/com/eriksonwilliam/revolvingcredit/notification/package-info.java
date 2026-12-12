/**
 * Módulo Notification.
 *
 * <p>Reage a eventos públicos dos outros módulos ({@code CreditLimitApproved},
 * {@code InvoiceClosed}, {@code PaymentApplied}) e grava um registro auditável
 * de cada notificação, idempotente por tipo e id de origem. Não tem regra de
 * negócio e não consulta nenhum outro módulo: usa só o que vem no evento.
 *
 * <p>Sem envio real de e-mail, SMS ou push e sem dados pessoais no registro:
 * limitação explícita desta versão. É dono da tabela {@code notification}.
 *
 * <p>Não publica API. Só o adapter de entrada em {@code infrastructure} conhece
 * os eventos dos outros módulos. {@code shared} é declarado porque o Spring
 * Modulith exige listar também módulos abertos quando a lista é explícita.
 */
@ApplicationModule(displayName = "Notification",
        allowedDependencies = {"creditline", "billing", "payment", "shared"})
package com.eriksonwilliam.revolvingcredit.notification;

import org.springframework.modulith.ApplicationModule;
