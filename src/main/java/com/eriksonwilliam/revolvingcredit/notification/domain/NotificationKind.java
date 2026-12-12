package com.eriksonwilliam.revolvingcredit.notification.domain;

/** Fato que originou a notificação; um por evento consumido. */
public enum NotificationKind {
    CREDIT_LIMIT_APPROVED,
    INVOICE_CLOSED,
    PAYMENT_APPLIED
}
