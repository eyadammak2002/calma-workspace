package calmaworkBE.integration;

import calmaworkBE.dao.NotificationPreferenceRepository;
import calmaworkBE.dao.NotificationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Notification;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.StatutPaiement;
import calmaworkBE.entities.enums.StatutReservation;
import calmaworkBE.entities.enums.TypeReservation;
import calmaworkBE.entities.enums.TypeSalle;
import calmaworkBE.entities.enums.NotificationChannel;
import calmaworkBE.entities.enums.NotificationStatus;
import calmaworkBE.entities.enums.NotificationType;
import calmaworkBE.service.impl.NotificationDispatchJob;
import calmaworkBE.service.impl.ReservationNotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "calma.notifications.dispatch-interval-ms=3600000")
class NotificationIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;

    private static final String PASSWORD = "motdepasse123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private NotificationPreferenceRepository preferenceRepository;
    @Autowired private ReservationNotificationService reservationNotificationService;
    @Autowired private NotificationDispatchJob dispatchJob;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private PlatformTransactionManager transactionManager;

    private String memberToken;
    private String otherToken;
    private String managerToken;
    private Reservation reservation;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        userRepository.save(compte("gerant-notif@calma.tn", Role.GERANT));
        User member = userRepository.save(compte("inscrit-notif@calma.tn", Role.INSCRIT));
        userRepository.save(compte("autre-notif@calma.tn", Role.INSCRIT));
        managerToken = login("gerant-notif@calma.tn");
        memberToken = login("inscrit-notif@calma.tn");
        otherToken = login("autre-notif@calma.tn");

        Salle salle = salleRepository.save(Salle.builder()
                .nom("Salle notification").capacite(6).type(TypeSalle.SALLE_REUNION).build());
        LocalDateTime debut = LocalDateTime.now(ZoneId.of("Africa/Tunis")).plusDays(3).withHour(14).withMinute(0).withSecond(0).withNano(0);
        reservation = reservationRepository.save(Reservation.builder()
                .user(member)
                .salle(salle)
                .dateDebut(debut)
                .dateFin(debut.plusHours(2))
                .typeReservation(TypeReservation.INDIVIDUELLE)
                .nombreParticipants(1)
                .statut(StatutReservation.CONFIRMEE)
                .statutPaiement(StatutPaiement.PAYE)
                .build());
    }

    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        preferenceRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("Les confirmations et rappels sont persistés, dédupliqués et cloisonnés par utilisateur")
    void confirmationOutboxEtBoiteUtilisateur() throws Exception {
        reservationNotificationService.paiementConfirme(reservation);
        reservationNotificationService.paiementConfirme(reservation);
        assertThat(notificationRepository.count()).isEqualTo(8);
        var due = new TransactionTemplate(transactionManager).execute(status ->
                notificationRepository.findDueForDelivery(
                        LocalDateTime.now(ZoneId.of("Africa/Tunis")).plusSeconds(1), PageRequest.of(0, 100)));
        assertThat(due).hasSize(2);

        dispatchJob.dispatchDue();
        assertThat(notificationRepository.findAll().stream()
                .filter(n -> n.getChannel() == NotificationChannel.IN_APP
                        && n.getNotificationType() == NotificationType.RESERVATION_CONFIRMATION)
                .map(Notification::getStatus))
                .as("notifications=%s, now=%s",
                        notificationRepository.findAll().stream()
                                .map(n -> n.getChannel() + "/" + n.getNotificationType() + "/" + n.getStatus()
                                        + "/" + n.getScheduledAt()).toList(),
                        LocalDateTime.now(ZoneId.of("Africa/Tunis")))
                .contains(NotificationStatus.SENT);

        String confirmationBody = mockMvc.perform(get("/api/notifications/me/inbox")
                        .header("Authorization", memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Réservation confirmée"))
                .andReturn().getResponse().getContentAsString();
        long notificationId = jsonMapper.readTree(confirmationBody).get(0).get("id").asLong();

        mockMvc.perform(get("/api/notifications/me/unread-count")
                        .header("Authorization", memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(1));

        mockMvc.perform(patch("/api/notifications/me/" + notificationId + "/read")
                        .header("Authorization", memberToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/notifications/me/unread-count")
                        .header("Authorization", memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(0));

        mockMvc.perform(patch("/api/notifications/me/" + notificationId + "/read")
                        .header("Authorization", otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/notifications/me/inbox")
                        .header("Authorization", otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        mockMvc.perform(get("/api/gerant/notifications/stats")
                        .header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmationsSent").value(1))
                .andExpect(jsonPath("$.remindersSent").value(0))
                .andExpect(jsonPath("$.pending").value(7));

        mockMvc.perform(get("/api/gerant/notifications/stats")
                        .header("Authorization", memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("La confirmation est envoyée dès la création, sans attendre le paiement")
    void confirmationDesLaCreation() {
        reservation.setStatutPaiement(StatutPaiement.EN_ATTENTE);
        reservationNotificationService.reservationCreee(reservation);
        assertThat(notificationRepository.findAll())
                .anyMatch(n -> n.getNotificationType() == NotificationType.RESERVATION_CONFIRMATION);
    }

    @Test
    @DisplayName("Élève du secondaire : notification d'attente de validation du parent, sans confirmation")
    void attenteValidationParent() {
        reservation.setStatut(calmaworkBE.entities.enums.StatutReservation.EN_ATTENTE_AUTORISATION);
        reservationNotificationService.reservationCreee(reservation);
        assertThat(notificationRepository.findAll())
                .isNotEmpty()
                .allMatch(n -> n.getNotificationType() == NotificationType.RESERVATION_PENDING_PARENT);
    }

    @Test
    @DisplayName("Les préférences désactivent les canaux et la configuration reprogramme les rappels")
    void preferencesCanauxEtReprogrammation() throws Exception {
        reservationNotificationService.paiementConfirme(reservation);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                                "/api/notifications/me/preferences")
                        .header("Authorization", memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"confirmationInApp":true,"confirmationEmail":false,"reminderInApp":true,
                                 "reminderEmail":false,"reminder24h":false,"reminder2h":true,
                                 "reminder30m":true,"pushEnabled":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmationEmail").value(false))
                .andExpect(jsonPath("$.pushEnabled").value(false));

        var reminders = notificationRepository.findAll().stream()
                .filter(n -> n.getNotificationType().name().startsWith("RESERVATION_REMINDER"))
                .toList();
        assertThat(reminders).hasSize(6);

        reservation.setStatut(StatutReservation.ANNULEE);
        reservationNotificationService.reservationAnnulee(reservation);
        assertThat(notificationRepository.findAll().stream()
                .filter(n -> n.getNotificationType().name().startsWith("RESERVATION_REMINDER"))
                .noneMatch(n -> n.getStatus() == NotificationStatus.PENDING)).isTrue();
    }

    private User compte(String email, Role role) {
        return User.builder().nom("Test").prenom("Inscrit").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD))
                .role(role).profil(role == Role.INSCRIT ? Profil.ETUDIANT : null).actif(true).build();
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
