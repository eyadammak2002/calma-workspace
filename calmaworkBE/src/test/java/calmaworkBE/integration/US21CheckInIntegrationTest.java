package calmaworkBE.integration;

import calmaworkBE.dao.ReservationPresenceRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.StatutReservation;
import calmaworkBE.entities.enums.TypeReservation;
import calmaworkBE.entities.enums.TypeSalle;
import calmaworkBE.service.impl.CheckInQrTokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class US21CheckInIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String CHECK_INS = "/api/suivi/check-ins";
    private static final String PASSWORD = "motdepasse21";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationPresenceRepository presenceRepository;
    @Autowired private CheckInQrTokenService qrTokenService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private String agentToken;
    private String inscritToken;
    private User inscrit;
    private Salle salle;
    private Reservation reservation;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        userRepository.save(User.builder().nom("Suivi").prenom("Lina").email("suivi21@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.AGENT_SUIVI).actif(true).build());
        inscrit = userRepository.save(User.builder().nom("Dupont").prenom("Nadia").email("inscrit21@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.INSCRIT)
                .profil(Profil.ETUDIANT).actif(true).build());
        agentToken = login("suivi21@calma.tn");
        inscritToken = login("inscrit21@calma.tn");
        salle = salleRepository.save(Salle.builder().nom("Salle S4").capacite(8)
                .type(TypeSalle.SALLE_REUNION).actif(true).build());

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);
        reservation = reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salle)
                .dateDebut(now.plusMinutes(5)).dateFin(now.plusMinutes(45))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statut(StatutReservation.CONFIRMEE).build());
    }

    @AfterEach
    void nettoyer() {
        presenceRepository.deleteAll();
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("QR de la réservation inscrit, présence persistée et visible au tableau de bord")
    void checkInSuccesEtTableauDeBord() throws Exception {
        String ownerResponse = mockMvc.perform(get("/api/reservations/me").header("Authorization", inscritToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aVenir[0].qrCodeToken").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String token = jsonMapper.readTree(ownerResponse).get("aVenir").get(0).get("qrCodeToken").asString();

        mockMvc.perform(post(CHECK_INS + "/scan").header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON).content(corps(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.peutConfirmer").value(true))
                .andExpect(jsonPath("$.inscritNom").value("Nadia Dupont"))
                .andExpect(jsonPath("$.salleNom").value("Salle S4"));

        mockMvc.perform(post(CHECK_INS + "/confirm").header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON).content(corps(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statutPresence").value("PRESENT"))
                .andExpect(jsonPath("$.heureArrivee").isNotEmpty())
                .andExpect(jsonPath("$.agentNom").value("Lina Suivi"));

        assertThat(presenceRepository.count()).isEqualTo(1);
        mockMvc.perform(get(CHECK_INS).param("date", LocalDate.now().toString()).header("Authorization", agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservationsPrevues").value(1))
                .andExpect(jsonPath("$.arrivees").value(1))
                .andExpect(jsonPath("$.reservations[0].statutPresence").value("PRESENT"));

        mockMvc.perform(post(CHECK_INS + "/confirm").header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON).content(corps(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Présence déjà enregistrée."));
    }

    @Test
    @DisplayName("QR inconnu ou agent non autorisé : validation refusée")
    void qrInconnuEtRoleRefuse() throws Exception {
        mockMvc.perform(post(CHECK_INS + "/scan").header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON).content(corps("qr-inconnu")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].message").value("QR Code invalide ou expiré."));

        mockMvc.perform(get(CHECK_INS).header("Authorization", inscritToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Réservation annulée, en attente ou d'un autre jour : arrivée refusée")
    void reservationsNonEligibles() throws Exception {
        Reservation annulee = reservationPour(LocalDate.now(), StatutReservation.ANNULEE);
        Reservation enAttente = reservationPour(LocalDate.now(), StatutReservation.EN_ATTENTE_AUTORISATION);
        Reservation autreJour = reservationPour(LocalDate.now().plusDays(1), StatutReservation.CONFIRMEE);

        verifierRefus(annulee, "Réservation annulée.");
        verifierRefus(enAttente, "Réservation non confirmée.");
        verifierRefus(autreJour, "La réservation ne correspond pas à la date du jour.");

        Reservation tropTot = reservationPour(LocalDate.now(), StatutReservation.CONFIRMEE);
        verifierRefus(tropTot, "Arrivée trop anticipée.");

        LocalDateTime finPasse = LocalDateTime.now().minusMinutes(30).truncatedTo(ChronoUnit.MINUTES);
        Reservation expiree = reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salle).dateDebut(finPasse.minusHours(1)).dateFin(finPasse)
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statut(StatutReservation.CONFIRMEE).build());
        verifierRefus(expiree, "Créneau expiré.");
    }

    private Reservation reservationPour(LocalDate date, StatutReservation statut) {
        LocalDateTime debut = date.equals(LocalDate.now())
                ? LocalDateTime.now().plusHours(1).truncatedTo(ChronoUnit.MINUTES)
                : date.atTime(12, 0);
        Reservation item = reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salle).dateDebut(debut).dateFin(debut.plusHours(1))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1).statut(statut).build());
        return item;
    }

    private void verifierRefus(Reservation item, String message) throws Exception {
        String token = qrTokenService.tokenFor(item, 24);
        mockMvc.perform(post(CHECK_INS + "/scan").header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON).content(corps(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.peutConfirmer").value(false))
                .andExpect(jsonPath("$.message").value(message));
    }

    private String corps(String token) {
        return "{\"token\":\"%s\"}".formatted(token);
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
