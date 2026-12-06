package calmaworkBE.integration;

import calmaworkBE.dao.PaiementRepository;
import calmaworkBE.dao.NotificationRepository;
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
import calmaworkBE.entities.enums.StatutPaiement;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US16 : POST /api/paiements — enregistrement d'un paiement.
 * GET  /api/paiements/a-encaisser — liste des réservations à encaisser.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class US16PaiementIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String PAIEMENTS = "/api/paiements";
    private static final String A_ENCAISSER = "/api/paiements/a-encaisser";
    private static final String PASSWORD = "motdepasse123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private PaiementRepository paiementRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private RegleReservationRepository regleRepository;
    @Autowired private TarifRepository tarifRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private String agentToken;
    private String inscritToken;
    private Salle salle;
    private Reservation reservation;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();

        userRepository.save(User.builder().nom("Agent").prenom("Paul").email("agent@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.AGENT_PAIEMENT).actif(true).build());
        userRepository.save(User.builder().nom("Inscrit").prenom("Marie").email("inscrit@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.INSCRIT)
                .profil(Profil.ETUDIANT).actif(true).build());

        agentToken = login("agent@calma.tn");
        inscritToken = login("inscrit@calma.tn");

        salle = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(8)
                .type(TypeSalle.SALLE_REUNION).actif(true).build());
        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .heureOuverture(LocalTime.of(8, 0)).heureFermeture(LocalTime.of(20, 0))
                .dureeMaxMinutes(480).tempsBattementMinutes(15).build());
        tarifRepository.save(Tarif.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .tarifHoraire(new BigDecimal("10.000")).tarifJournalier(new BigDecimal("50.000"))
                .devise("TND").build());

        User inscrit = userRepository.findByEmail("inscrit@calma.tn").orElseThrow();
        LocalDate jour = LocalDate.now().plusDays(1);
        reservation = reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salle)
                .dateDebut(jour.atTime(10, 0)).dateFin(jour.atTime(12, 0))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .montantTotal(new BigDecimal("20.000")).build());
    }

    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        paiementRepository.deleteAll();
        reservationRepository.deleteAll();
        tarifRepository.deleteAll();
        regleRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ------------------------------------------------------------------ Test 1 : succès

    @Test
    @DisplayName("Test 1 — paiement ESPECES : 201, statutPaiement = PAYE, référence REC-YYYY-NNNN")
    void paiementEspeces_succes() throws Exception {
        mockMvc.perform(post(PAIEMENTS).contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", agentToken)
                        .content(corps(reservation.getId(), "ESPECES")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.referenceRecu").value(org.hamcrest.Matchers.matchesPattern("REC-\\d{4}-\\d{4}")))
                .andExpect(jsonPath("$.montant").value(20.0))
                .andExpect(jsonPath("$.modePaiement").value("ESPECES"))
                .andExpect(jsonPath("$.salleNom").value("Salle Atlas"))
                .andExpect(jsonPath("$.inscritNom").value("Marie Inscrit"));

        Reservation updated = reservationRepository.findById(reservation.getId()).orElseThrow();
        assertThat(updated.getStatutPaiement()).isEqualTo(StatutPaiement.PAYE);
    }

    // ------------------------------------------------------------------ Test 2 : déjà payée → 400

    @Test
    @DisplayName("Test 2 — réservation déjà payée → 400 avec message explicite")
    void dejaPayee_retourne400() throws Exception {
        // Premier paiement
        mockMvc.perform(post(PAIEMENTS).contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", agentToken)
                        .content(corps(reservation.getId(), "CARTE")))
                .andExpect(status().isCreated());

        // Deuxième tentative sur la même réservation
        mockMvc.perform(post(PAIEMENTS).contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", agentToken)
                        .content(corps(reservation.getId(), "ESPECES")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].message")
                        .value(org.hamcrest.Matchers.containsString("déjà été payée")));
    }

    // ------------------------------------------------------------------ Test 3 : mauvais rôle → 403

    @Test
    @DisplayName("Test 3 — un inscrit appelle POST /api/paiements → 403")
    void mauvaisRole_retourne403() throws Exception {
        mockMvc.perform(post(PAIEMENTS).contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", inscritToken)
                        .content(corps(reservation.getId(), "ESPECES")))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ Test 4 : liste à encaisser

    @Test
    @DisplayName("Test 4 — GET /a-encaisser renvoie les réservations EN_ATTENTE non annulées")
    void listeAEncaisser() throws Exception {
        mockMvc.perform(get(A_ENCAISSER).header("Authorization", agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].id").value(reservation.getId()))
                .andExpect(jsonPath("$[0].salleNom").value("Salle Atlas"))
                .andExpect(jsonPath("$[0].montantTotal").value(20.0));
    }

    // ------------------------------------------------------------------ Test 5 : sans token → 401

    @Test
    @DisplayName("Test 5 — sans token → 401")
    void sansToken_retourne401() throws Exception {
        mockMvc.perform(post(PAIEMENTS).contentType(MediaType.APPLICATION_JSON)
                        .content(corps(reservation.getId(), "ESPECES")))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ Helpers

    private String corps(Long reservationId, String mode) {
        return "{\"reservationId\":%d,\"modePaiement\":\"%s\"}".formatted(reservationId, mode);
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
