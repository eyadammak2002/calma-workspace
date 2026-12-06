package calmaworkBE.entities.enums;

public enum NotificationType {
    RESERVATION_CONFIRMATION,
    /** Élève du secondaire : réservation en attente de la validation du parent. */
    RESERVATION_PENDING_PARENT,
    RESERVATION_REMINDER_24H,
    RESERVATION_REMINDER_2H,
    RESERVATION_REMINDER_30M,
    RESERVATION_MODIFIED,
    RESERVATION_CANCELLED
}
