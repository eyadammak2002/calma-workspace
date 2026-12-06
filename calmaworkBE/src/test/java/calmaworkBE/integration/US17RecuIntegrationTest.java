package calmaworkBE.integration;

import calmaworkBE.dao.PaiementRepository;
import calmaworkBE.dao.NotificationRepository;
import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.TarifRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Paiement;
import calmaworkBE.entities.RegleReservation;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.Tarif;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.ModePaiement;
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
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US17 : GET /api/paiements/{id}/recu         — reçu JSON.
 *        GET /api/paiements/{id}/recu/pdf      — reçu PDF.
 *        GET /api/paiements/historique         — historique.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class US17RecuIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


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
    private Paiement paiement;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();

        User agent = userRepository.save(User.builder()
                .nom("Agent").prenom("Paul").email("agent17@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD))
                .role(Role.AGENT_PAIEMENT).actif(true).build());

        User inscrit = userRepository.save(User.builder()
                .nom("Inscrit").prenom("Marie").email("inscrit17@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD))
                .role(Role.INSCRIT).profil(Profil.ETUDIANT).actif(true).build());

        agentToken = login("agent17@calma.tn");

        Salle salle = salleRepository.save(Salle.builder()
                .nom("Salle Jasmin").capacite(6)
                .type(TypeSalle.SALLE_REVISION).actif(true).build());

        regleRepository.save(RegleReservation.builder()
                .typeSalle(TypeSalle.SALLE_REVISION)
                .heureOuverture(LocalTime.of(8, 0))
                .heureFermeture(LocalTime.of(20, 0))
                .dureeMaxMinutes(480).tempsBattementMinutes(15).build());

        tarifRepository.save(Tarif.builder()
                .typeSalle(TypeSalle.SALLE_REVISION)
                .tarifHoraire(new BigDecimal("5.000"))
                .tarifJournalier(new BigDecimal("25.000"))
                .devise("TND").build());

        LocalDate jour = LocalDate.now().plusDays(2);
        Reservation reservation = reservationRepository.save(Reservation.builder()
                .user(inscrit).salle(salle)
                .dateDebut(jour.atTime(9, 0)).dateFin(jour.atTime(11, 0))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1)
                .statutPaiement(StatutPaiement.PAYE)
                .montantTotal(new BigDecimal("10.000")).build());

        paiement = paiementRepository.save(Paiement.builder()
                .reservation(reservation).agent(agent)
                .montant(new BigDecimal("10.000"))
                .modePaiement(ModePaiement.ESPECES)
                .datePaiement(LocalDateTime.now())
                .referenceRecu("REC-2026-0001").build());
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

    // ------------------------------------------------------------------ Test 1 : reçu JSON

    @Test
    @DisplayName("Test 1 — GET /{id}/recu : 200 avec tous les champs obligatoires")
    void getRecu_succes() throws Exception {
        mockMvc.perform(get("/api/paiements/{id}/recu", paiement.getId())
                        .header("Authorization", agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceRecu").value("REC-2026-0001"))
                .andExpect(jsonPath("$.montant").value(10.0))
                .andExpect(jsonPath("$.modePaiement").value("ESPECES"))
                .andExpect(jsonPath("$.inscritNom").value("Marie Inscrit"))
                .andExpect(jsonPath("$.salleNom").value("Salle Jasmin"))
                .andExpect(jsonPath("$.agentNom").value("Paul Agent"));
    }

    // ------------------------------------------------------------------ Test 2 : reçu PDF

    @Test
    @DisplayName("Test 2 — GET /{id}/recu/pdf : 200 Content-Type application/pdf")
    void getRecuPdf_succes() throws Exception {
        mockMvc.perform(get("/api/paiements/{id}/recu/pdf", paiement.getId())
                        .header("Authorization", agentToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    // ------------------------------------------------------------------ Test 3 : introuvable → 400

    @Test
    @DisplayName("Test 3 — GET /{id}/recu avec id inexistant → 400")
    void getRecu_introuvable() throws Exception {
        mockMvc.perform(get("/api/paiements/{id}/recu", 99999L)
                        .header("Authorization", agentToken))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ Test 4 : historique

    @Test
    @DisplayName("Test 4 — GET /historique : 200 avec au moins un paiement")
    void historique_succes() throws Exception {
        mockMvc.perform(get("/api/paiements/historique")
                        .header("Authorization", agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].referenceRecu").value("REC-2026-0001"))
                .andExpect(jsonPath("$[0].salleNom").value("Salle Jasmin"));
    }

    // ------------------------------------------------------------------ Test 5 : sans token → 401

    @Test
    @DisplayName("Test 5 — sans token → 401")
    void sansToken_retourne401() throws Exception {
        mockMvc.perform(get("/api/paiements/{id}/recu", paiement.getId()))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ Helper

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
