package calmaworkBE.service.impl;

import calmaworkBE.dao.NotificationPreferenceRepository;
import calmaworkBE.dao.NotificationRepository;
import calmaworkBE.entities.Notification;
import calmaworkBE.entities.NotificationPreference;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.enums.NotificationChannel;
import calmaworkBE.entities.enums.NotificationStatus;
import calmaworkBE.entities.enums.NotificationType;
import calmaworkBE.entities.enums.StatutReservation;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Component
@RequiredArgsConstructor
public class NotificationDispatchJob {
    private static final List<NotificationType> REMINDERS = List.of(
            NotificationType.RESERVATION_REMINDER_24H,
            NotificationType.RESERVATION_REMINDER_2H,
            NotificationType.RESERVATION_REMINDER_30M);
    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationProperties settings;
    private final EmailService emailService;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${calma.notifications.dispatch-interval-ms:30000}", initialDelay = 10000)
    @Transactional
    public void dispatchDue() {
        LocalDateTime now = maintenant();
        List<Notification> due = notificationRepository.findDueForDelivery(now, PageRequest.of(0, 100));
        for (Notification notification : due) {
            traiter(notification, now);
        }
    }

    private void traiter(Notification notification, LocalDateTime now) {
        if (!reservationToujoursValide(notification)) {
            notification.setStatus(NotificationStatus.CANCELLED);
            notification.setErrorMessage("La réservation ne permet plus l'envoi de cette notification.");
            return;
        }
        if (!canalEncoreAutorise(notification)) {
            notification.setStatus(NotificationStatus.CANCELLED);
            notification.setErrorMessage("Canal désactivé dans les préférences ou les paramètres.");
            return;
        }

        notification.setStatus(NotificationStatus.PROCESSING);
        if (notification.getChannel() == NotificationChannel.IN_APP) {
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(now);
            notification.setErrorMessage(null);
            return;
        }

        boolean sent = emailService.envoyerNotificationReservation(
                notification.getReservation(), notification.getNotificationType(), settings.getLocationLabel(),
                REMINDERS.contains(notification.getNotificationType())
                        ? (int) java.time.Duration.between(notification.getScheduledAt(),
                                notification.getReservation().getDateDebut()).toMinutes() : 0);
        if (sent) {
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(now);
            notification.setErrorMessage(null);
        } else {
            echouer(notification, now, "L'envoi e-mail n'a pas abouti (SMTP absent ou indisponible).");
        }
    }

    private boolean reservationToujoursValide(Notification notification) {
        Reservation reservation = notification.getReservation();
        NotificationType type = notification.getNotificationType();
        if (type == NotificationType.RESERVATION_CANCELLED) {
            return reservation != null && reservation.getStatut() == StatutReservation.ANNULEE;
        }
        if (type == NotificationType.RESERVATION_PENDING_PARENT) {
            return reservation != null && reservation.getStatut() == StatutReservation.EN_ATTENTE_AUTORISATION;
        }
        if (reservation == null || reservation.getStatut() != StatutReservation.CONFIRMEE) return false;
        return true;
    }

    private boolean canalEncoreAutorise(Notification notification) {
        if (notification.getChannel() == NotificationChannel.IN_APP && !settings.isInAppEnabled()) return false;
        if (notification.getChannel() == NotificationChannel.EMAIL && !settings.isEmailEnabled()) return false;

        NotificationPreference preference = preferenceRepository.findByUserId(notification.getUser().getId())
                .orElse(null);
        if (preference == null) return true;
        if (REMINDERS.contains(notification.getNotificationType())) {
            if (notification.getChannel() == NotificationChannel.IN_APP && !preference.isReminderInApp()) return false;
            if (notification.getChannel() == NotificationChannel.EMAIL && !preference.isReminderEmail()) return false;
            return switch (notification.getNotificationType()) {
                case RESERVATION_REMINDER_24H -> preference.isReminder24h();
                case RESERVATION_REMINDER_2H -> preference.isReminder2h();
                case RESERVATION_REMINDER_30M -> preference.isReminder30m();
                default -> false;
            };
        }
        if (notification.getNotificationType() == NotificationType.RESERVATION_CONFIRMATION
                || notification.getNotificationType() == NotificationType.RESERVATION_PENDING_PARENT) {
            return notification.getChannel() == NotificationChannel.IN_APP
                    ? preference.isConfirmationInApp() : preference.isConfirmationEmail();
        }
        return true;
    }

    private void echouer(Notification notification, LocalDateTime now, String message) {
        notification.setRetryCount(notification.getRetryCount() + 1);
        notification.setErrorMessage(message);
        if (notification.getRetryCount() >= settings.getMaxAttempts()) {
            notification.setStatus(NotificationStatus.FAILED);
        } else {
            notification.setStatus(NotificationStatus.PENDING);
            notification.setScheduledAt(now.plusMinutes(settings.getRetryDelayMinutes()));
        }
    }

    private LocalDateTime maintenant() {
        return LocalDateTime.now(clock.withZone(ZoneId.of(settings.getTimezone())));
    }
}
