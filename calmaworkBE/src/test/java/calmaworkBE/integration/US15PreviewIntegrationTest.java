package calmaworkBE.integration;

import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.TarifRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.RegleReservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.Tarif;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.TypeSalle;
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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US15 : POST /api/reservations/preview — calcul du récapitulatif et du tarif le plus avantageux.
 * Tarif utilisé : 10 DT/h, 50 DT/jour → journalier avantageux au-delà de 5 h.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class US15PreviewIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String PREVIEW = "/api/reservations/preview";
    private static final String PASSWORD = "motdepasse123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private RegleReservationRepository regleRepository;
    @Autowired private TarifRepository tarifRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private final LocalDate jour = LocalDate.now().plusDays(7);
    private String inscritToken;
    private Salle salle;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        userRepository.save(User.builder().nom("Nom").prenom("Prenom").email("inscrit@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.INSCRIT)
                .profil(Profil.ETUDIANT).actif(true).build());
        inscritToken = login("inscrit@calma.tn");

        salle = salleRepository.save(Salle.builder().nom("Salle Oasis").capacite(8)
                .type(TypeSalle.SALLE_REUNION).actif(true).build());
        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .heureOuverture(LocalTime.of(8, 0)).heureFermeture(LocalTime.of(20, 0))
                .dureeMaxMinutes(480).tempsBattementMinutes(15).build());
        // 10 DT/h, 50 DT/jour : le journalier gagne au-delà de 5 h exactes
        tarifRepository.save(Tarif.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .tarifHoraire(new BigDecimal("10.000")).tarifJournalier(new BigDecimal("50.000"))
                .devise("TND").build());
    }

    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        tarifRepository.deleteAll();
        regleRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ------------------------------------------------------------------ Test 1 : tarif horaire appliqué

    @Test
    @DisplayName("Test 1 — 2 h à 10 DT/h = 20 DT < 50 DT/jour → mode HORAIRE, montantTotal = 20 DT")
    void tarifHoraireApplique() throws Exception {
        preview("10:00", "12:00", "INDIVIDUELLE", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salleId").value(salle.getId()))
                .andExpect(jsonPath("$.salleNom").value("Salle Oasis"))
                .andExpect(jsonPath("$.heureDebut").value("10:00"))
                .andExpect(jsonPath("$.heureFin").value("12:00"))
                .andExpect(jsonPath("$.dureeMinutes").value(120))
                .andExpect(jsonPath("$.typeReservation").value("INDIVIDUELLE"))
                .andExpect(jsonPath("$.nombreParticipants").value(1))
                .andExpect(jsonPath("$.tarifHoraire").value(10.0))
                .andExpect(jsonPath("$.tarifJournalier").value(50.0))
                .andExpect(jsonPath("$.montantHoraire").value(20.0))
                .andExpect(jsonPath("$.montantTotal").value(20.0))
                .andExpect(jsonPath("$.modeRetenu").value("HORAIRE"))
                .andExpect(jsonPath("$.devise").value("TND"));
    }

    // ------------------------------------------------------------------ Test 2 : tarif journalier plus avantageux

    @Test
    @DisplayName("Test 2 — 6 h à 10 DT/h = 60 DT > 50 DT/jour → mode JOURNALIER, montantTotal = 50 DT")
    void tarifJournalierPlusAvantageux() throws Exception {
        preview("09:00", "15:00", "GROUPE", 4)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dureeMinutes").value(360))
                .andExpect(jsonPath("$.montantHoraire").value(60.0))
                .andExpect(jsonPath("$.montantTotal").value(50.0))
                .andExpect(jsonPath("$.modeRetenu").value("JOURNALIER"))
                .andExpect(jsonPath("$.nombreParticipants").value(4));
    }

    // ------------------------------------------------------------------ Test 3 : aucune réservation créée

    @Test
    @DisplayName("Test 3 — l'appel au preview ne crée aucune réservation en base")
    void aucuneReservationCreee() throws Exception {
        preview("10:00", "12:00", "INDIVIDUELLE", null).andExpect(status().isOk());
        assertThat(reservationRepository.count()).isZero();
    }

    // ------------------------------------------------------------------ Cas d'erreur

    @Test
    @DisplayName("401 sans token")
    void sansToken() throws Exception {
        mockMvc.perform(post(PREVIEW).contentType(MediaType.APPLICATION_JSON)
                .content(corps(salle.getId(), "10:00", "12:00", "INDIVIDUELLE", null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("400 si aucun tarif défini pour le type de salle")
    void sansTarifConfigure() throws Exception {
        tarifRepository.deleteAll();
        preview("10:00", "12:00", "INDIVIDUELLE", null).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ Helpers

    private ResultActions preview(String debut, String fin, String type, Integer participants) throws Exception {
        return mockMvc.perform(post(PREVIEW)
                .header("Authorization", inscritToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corps(salle.getId(), debut, fin, type, participants)));
    }

    private String corps(Long salleId, String debut, String fin, String type, Integer participants) {
        return """
                {"salleId":%d,"date":"%s","heureDebut":"%s","heureFin":"%s","typeReservation":"%s","nombreParticipants":%s}
                """.formatted(salleId, jour, debut, fin, type, participants);
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
