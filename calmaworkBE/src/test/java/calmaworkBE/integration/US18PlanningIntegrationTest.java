package calmaworkBE.integration;

import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.TarifRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.RegleReservation;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.Tarif;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.StatutReservation;
import calmaworkBE.entities.enums.TypeReservation;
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
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US18 : GET /api/planning/jour?date=YYYY-MM-DD
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class US18PlanningIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String PLANNING_JOUR = "/api/planning/jour";
    private static final String PASSWORD = "motdepasse18";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private RegleReservationRepository regleRepository;
    @Autowired private TarifRepository tarifRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private String agentSuiviToken;
    private String inscritToken;
    private LocalDate jourTest;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        jourTest = LocalDate.now().plusDays(3);

        userRepository.save(User.builder().nom("Suivi").prenom("Alice").email("suivi18@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.AGENT_SUIVI).actif(true).build());

        User inscrit = userRepository.save(User.builder().nom("Dupont").prenom("Jean").email("inscrit18@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.INSCRIT)
                .profil(Profil.ETUDIANT).actif(true).build());

        agentSuiviToken = login("suivi18@calma.tn");
        inscritToken    = login("inscrit18@calma.tn");

        Salle salleA = salleRepository.save(Salle.builder().nom("Salle Alfa").capacite(4)
                .type(TypeSalle.SALLE_INDIVIDUELLE).actif(true).build());
        Salle salleB = salleRepository.save(Salle.builder().nom("Salle Beta").capacite(10)
                .type(TypeSalle.SALLE_REUNION).actif(true).build());

        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_INDIVIDUELLE)
                .heureOuverture(LocalTime.of(8, 0)).heureFermeture(LocalTime.of(20, 0))
                .dureeMaxMinutes(240).tempsBattementMinutes(15).build());
        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .heureOuverture(LocalTime.of(8, 0)).heureFermeture(LocalTime.of(20, 0))
                .dureeMaxMinutes(480).tempsBattementMinutes(30).build());

        tarifRepository.save(Tarif.builder().typeSalle(TypeSalle.SALLE_INDIVIDUELLE)
                .tarifHoraire(new BigDecimal("3.000")).tarifJournalier(new BigDecimal("15.000"))
                .devise("TND").build());
        tarifRepository.save(Tarif.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .tarifHoraire(new BigDecimal("8.000")).tarifJournalier(new BigDecimal("40.000"))
                .devise("TND").build());

        // Créneau CONFIRMEE sur Salle Alfa au jour de test
        reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salleA)
                .dateDebut(jourTest.atTime(9, 0)).dateFin(jourTest.atTime(11, 0))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statut(StatutReservation.CONFIRMEE)
                .montantTotal(new BigDecimal("6.000")).build());

        // Créneau CONFIRMEE sur Salle Alfa au jour de test (2nd créneau, plus tard)
        reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salleA)
                .dateDebut(jourTest.atTime(14, 0)).dateFin(jourTest.atTime(16, 0))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statut(StatutReservation.CONFIRMEE)
                .montantTotal(new BigDecimal("6.000")).build());

        // Créneau ANNULEE sur Salle Beta : ne doit PAS apparaître dans le planning
        reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salleB)
                .dateDebut(jourTest.atTime(10, 0)).dateFin(jourTest.atTime(12, 0))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statut(StatutReservation.ANNULEE)
                .montantTotal(new BigDecimal("16.000")).build());

        // Créneau CONFIRMEE au lendemain : ne doit PAS apparaître dans le planning du jourTest
        reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salleA)
                .dateDebut(jourTest.plusDays(1).atTime(9, 0)).dateFin(jourTest.plusDays(1).atTime(11, 0))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statut(StatutReservation.CONFIRMEE)
                .montantTotal(new BigDecimal("6.000")).build());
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

    // ------------------------------------------------------------------ Test 1 : planning correct

    @Test
    @DisplayName("Test 1 — planning du jour : salles triées, créneaux CONFIRMEE uniquement, chronologiques")
    void planningDuJour_succes() throws Exception {
        mockMvc.perform(get(PLANNING_JOUR)
                        .param("date", jourTest.toString())
                        .header("Authorization", agentSuiviToken))
                .andExpect(status().isOk())
                // 2 salles actives retournées
                .andExpect(jsonPath("$.length()").value(2))
                // Première salle = Salle Alfa (tri alphabétique)
                .andExpect(jsonPath("$[0].salleNom").value("Salle Alfa"))
                // 2 créneaux CONFIRMEE sur Salle Alfa
                .andExpect(jsonPath("$[0].creneaux.length()").value(2))
                // Premier créneau à 09:00
                .andExpect(jsonPath("$[0].creneaux[0].heureDebut").value("09:00"))
                .andExpect(jsonPath("$[0].creneaux[0].heureFin").value("11:00"))
                .andExpect(jsonPath("$[0].creneaux[0].inscritNom").value("Jean Dupont"))
                .andExpect(jsonPath("$[0].creneaux[0].inscritProfil").value("ETUDIANT"))
                // Deuxième créneau à 14:00
                .andExpect(jsonPath("$[0].creneaux[1].heureDebut").value("14:00"))
                // Deuxième salle = Salle Beta : ANNULEE exclue → 0 créneaux
                .andExpect(jsonPath("$[1].salleNom").value("Salle Beta"))
                .andExpect(jsonPath("$[1].creneaux.length()").value(0));
    }

    // ------------------------------------------------------------------ Test 2 : inscrit → 403

    @Test
    @DisplayName("Test 2 — un inscrit appelle GET /api/planning/jour → 403")
    void inscrit_retourne403() throws Exception {
        mockMvc.perform(get(PLANNING_JOUR)
                        .param("date", jourTest.toString())
                        .header("Authorization", inscritToken))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ Test 3 : sans token → 401

    @Test
    @DisplayName("Test 3 — sans token → 401")
    void sansToken_retourne401() throws Exception {
        mockMvc.perform(get(PLANNING_JOUR).param("date", jourTest.toString()))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ Test 4 : date par défaut = aujourd'hui

    @Test
    @DisplayName("Test 4 — sans paramètre date : utilise aujourd'hui, retourne un tableau")
    void sansDate_utiliseLeDateDuJour() throws Exception {
        mockMvc.perform(get(PLANNING_JOUR).header("Authorization", agentSuiviToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    // ------------------------------------------------------------------ Helper

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
