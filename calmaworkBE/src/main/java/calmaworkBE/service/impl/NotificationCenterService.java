package calmaworkBE.service.impl;

import calmaworkBE.dao.NotificationPreferenceRepository;
import calmaworkBE.dao.NotificationRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.dto.NotificationAdminStatsResponse;
import calmaworkBE.dto.NotificationPreferencesRequest;
import calmaworkBE.dto.NotificationPreferencesResponse;
import calmaworkBE.dto.NotificationResponse;
import calmaworkBE.entities.Notification;
import calmaworkBE.entities.NotificationPreference;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.NotificationChannel;
import calmaworkBE.entities.enums.NotificationStatus;
import calmaworkBE.entities.enums.NotificationType;
import calmaworkBE.exception.BusinessValidationException;
import calmaworkBE.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationCenterService {
    private static final List<NotificationType> REMINDERS = List.of(
            NotificationType.RESERVATION_REMINDER_24H,
            NotificationType.RESERVATION_REMINDER_2H,
            NotificationType.RESERVATION_REMINDER_30M);
    private static final List<NotificationType> CONFIRMATIONS = List.of(NotificationType.RESERVATION_CONFIRMATION,
            NotificationType.RESERVATION_PENDING_PARENT);

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationProperties settings;
    private final UserRepository userRepository;
    private final ReservationNotificationService reservationNotificationService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<NotificationResponse> inbox(String email) {
        User user = utilisateur(email);
        return notificationRepository.findTop50ByUserIdAndChannelAndStatusOrderByCreatedAtDesc(
                        user.getId(), NotificationChannel.IN_APP, NotificationStatus.SENT).stream()
                .map(n -> NotificationResponse.from(n, false))
                .toList();
    }

    @Transactional(readOnly = true)
    public long unreadCount(String email) {
        return notificationRepository.countByUserIdAndChannelAndStatusAndReadFalse(
                utilisateur(email).getId(), NotificationChannel.IN_APP, NotificationStatus.SENT);
    }

    @Transactional
    public void marquerToutesLues(String email) {
        notificationRepository.marquerToutesLues(utilisateur(email).getId());
    }

    @Transactional
    public void marquerLue(String email, Long id) {
        Notification notification = notificationRepository.findByIdAndUserId(id, utilisateur(email).getId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification introuvable"));
        notification.setRead(true);
    }

    @Transactional(readOnly = true)
    public NotificationPreferencesResponse preferences(String email) {
        User user = utilisateur(email);
        return NotificationPreferencesResponse.from(preferenceRepository.findByUserId(user.getId())
                .orElseGet(() -> NotificationPreference.builder().user(user).build()));
    }

    @Transactional
    public NotificationPreferencesResponse modifierPreferences(String email, NotificationPreferencesRequest request) {
        User user = utilisateur(email);
        NotificationPreference preference = preferenceRepository.findByUserId(user.getId())
                .orElseGet(() -> NotificationPreference.builder().user(user).build());
        preference.setConfirmationInApp(request.confirmationInApp());
        preference.setConfirmationEmail(request.confirmationEmail());
        preference.setReminderInApp(request.reminderInApp());
        preference.setReminderEmail(request.reminderEmail());
        preference.setReminder24h(request.reminder24h());
        preference.setReminder2h(request.reminder2h());
        preference.setReminder30m(request.reminder30m());
        preference.setPushEnabled(false);
        return NotificationPreferencesResponse.from(preferenceRepository.save(preference));
    }

    @Transactional(readOnly = true)
    public NotificationAdminStatsResponse statistiques() {
        return new NotificationAdminStatsResponse(
                notificationRepository.countByNotificationTypeInAndStatus(CONFIRMATIONS, NotificationStatus.SENT),
                notificationRepository.countByStatusAndNotificationTypeIn(NotificationStatus.SENT, REMINDERS),
                notificationRepository.countByStatus(NotificationStatus.FAILED),
                notificationRepository.countByStatus(NotificationStatus.PENDING));
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> recentes(String status) {
        NotificationStatus filter = null;
        if (status != null && !status.isBlank()) {
            try {
                filter = NotificationStatus.valueOf(status);
            } catch (IllegalArgumentException e) {
                throw new BusinessValidationException("status", "Statut de notification invalide.");
            }
        }
        List<Notification> notifications = filter == null
                ? notificationRepository.findAll(org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "createdAt")).stream().limit(100).toList()
                : notificationRepository.findRecentByStatus(filter, PageRequest.of(0, 100));
        return notifications.stream().map(n -> NotificationResponse.from(n, true)).toList();
    }

    @Transactional
    public NotificationResponse relancer(Long id) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification introuvable"));
        if (notification.getStatus() != NotificationStatus.FAILED) {
            throw new BusinessValidationException("status", "Seule une notification en échec peut être relancée.");
        }
        notification.setStatus(NotificationStatus.PENDING);
        notification.setRetryCount(0);
        notification.setScheduledAt(maintenant());
        notification.setErrorMessage("Relance manuelle demandée.");
        return NotificationResponse.from(notificationRepository.save(notification), true);
    }

    private User utilisateur(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur introuvable"));
    }

    private LocalDateTime maintenant() {
        return LocalDateTime.now(clock.withZone(ZoneId.of(settings.getTimezone())));
    }
}
