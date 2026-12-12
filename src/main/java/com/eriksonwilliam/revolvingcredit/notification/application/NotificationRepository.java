package com.eriksonwilliam.revolvingcredit.notification.application;

import com.eriksonwilliam.revolvingcredit.notification.domain.Notification;

/** Porta de persistência das notificações. */
public interface NotificationRepository {

    /**
     * Grava a notificação se ainda não existe uma do mesmo tipo e origem.
     *
     * @return {@code true} se gravou; {@code false} se já existia, sem alterar a existente
     */
    boolean addIfAbsent(Notification notification);
}
