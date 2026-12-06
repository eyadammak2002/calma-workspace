package calmaworkBE.integration;

import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.TarifRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.Tarif;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.TypeSalle;
import calmaworkBE.service.interfaces.TarifService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US14 : API des tarifs (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TarifIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String TARIFS = "/api/tarifs";
    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TarifRepository tarifRepository;
    @Autowired
    private SalleRepository salleRepository;
    @Autowired
    private ReservationRepository reservationRepository;
    @Autowired
    private TarifService tarifService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private String gerantToken;
    private String inscritToken;
    private String paiementToken;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        createUser("gerant@calma.tn", Role.GERANT, null);
        createUser("inscrit@calma.tn", Role.INSCRIT, Profil.ENTREPRENEUR);
        createUser("paiement@calma.tn", Role.AGENT_PAIEMENT, null);
        gerantToken = login("gerant@calma.tn");
        inscritToken = login("inscrit@calma.tn");
        paiementToken = login("paiement@calma.tn");
    }

    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        tarifRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User createUser(String email, Role role, Profil profil) {
        return userRepository.save(User.builder().nom("Nom").prenom("Prenom").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(role).profil(profil).actif(true).build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private ResultActions putTarif(String token, String type, Object horaire, Object journalier) throws Exception {
        return mockMvc.perform(put(TARIFS + "/" + type).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tarifHoraire\":%s,\"tarifJournalier\":%s}".formatted(horaire, journalier)));
    }

    // ------------------------------------------------------------------ Test 1

    @Test
    @DisplayName("Test 1 - le gérant crée (201) puis met à jour (200) un tarif ; un seul tarif par type")
    void creationEtMiseAJour() throws Exception {
        putTarif(gerantToken, "SALLE_REUNION", 10, 50)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.typeSalle").value("SALLE_REUNION"))
                .andExpect(jsonPath("$.typeLibelle").value("Salle de réunion"))
                .andExpect(jsonPath("$.tarifHoraire").value(10.0))
                .andExpect(jsonPath("$.tarifJournalier").value(50.0))
                .andExpect(jsonPath("$.devise").value("TND"))
                .andExpect(jsonPath("$.configure").value(true))
                .andExpect(jsonPath("$.updatedAt").exists());

        putTarif(gerantToken, "SALLE_REUNION", 12.5, 55.250)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tarifHoraire").value(12.5))
                .andExpect(jsonPath("$.tarifJournalier").value(55.25));

        assertThat(tarifRepository.count()).isEqualTo(1);
        assertThat(tarifRepository.findByTypeSalle(TypeSalle.SALLE_REUNION).orElseThrow().getTarifHoraire())
                .isEqualByComparingTo("12.5");
    }

    @Test
    @DisplayName("GET : les 4 types (non configurés compris), lisible par tout utilisateur connecté ; 401 sans token")
    void lecture() throws Exception {
        putTarif(gerantToken, "SALLE_REVISION", 5, 30).andExpect(status().isCreated());
        mockMvc.perform(get(TARIFS).header("Authorization", inscritToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(TypeSalle.values().length)))
                .andExpect(jsonPath("$[?(@.typeSalle == 'SALLE_REVISION')].configure").value(true))
                .andExpect(jsonPath("$[?(@.typeSalle == 'SALLE_REUNION')].configure").value(false));
        mockMvc.perform(get(TARIFS + "/SALLE_REVISION").header("Authorization", paiementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tarifJournalier").value(30.0));
        mockMvc.perform(get(TARIFS)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ Test 2

    @Test
    @DisplayName("Test 2 - 400 si un tarif est nul ou négatif, manquant, trop précis, ou si le type est inconnu")
    void validation() throws Exception {
        putTarif(gerantToken, "SALLE_REUNION", 0, 50)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("tarifHoraire"));
        putTarif(gerantToken, "SALLE_REUNION", 10, -5)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("tarifJournalier"));
        putTarif(gerantToken, "SALLE_REUNION", null, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", hasSize(2)));
        putTarif(gerantToken, "SALLE_REUNION", 10.0001, 50)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("tarifHoraire"));
        putTarif(gerantToken, "SALLE_REUNION", 20, 15) // journalier < horaire
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("tarifJournalier"));
        putTarif(gerantToken, "COWORKING", 10, 50).andExpect(status().isBadRequest());
        assertThat(tarifRepository.count()).isZero();
    }

    @Test
    @DisplayName("Test 2 - 403 pour un inscrit ou un agent ; rien n'est enregistré")
    void reserveAuGerant() throws Exception {
        putTarif(inscritToken, "SALLE_REUNION", 10, 50).andExpect(status().isForbidden());
        putTarif(paiementToken, "SALLE_REUNION", 10, 50).andExpect(status().isForbidden());
        assertThat(tarifRepository.count()).isZero();
    }

    // ------------------------------------------------------------------ Test 3

    @Test
    @DisplayName("Test 3 - modifier un tarif ne change pas le montant d'une réservation déjà enregistrée")
    void reservationsExistantesIntactes() throws Exception {
        putTarif(gerantToken, "SALLE_REUNION", 10, 50).andExpect(status().isCreated());
        User inscrit = userRepository.findByEmail("inscrit@calma.tn").orElseThrow();
        Salle atlas = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(6).type(TypeSalle.SALLE_REUNION).build());
        LocalDate jour = LocalDate.now().plusDays(3);
        // Réservation de 2 h chiffrée avec le tarif en vigueur : 20 DT
        BigDecimal montant = tarifService.calculerMeilleurTarif(TypeSalle.SALLE_REUNION, 120).montant();
        Reservation reservation = reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas)
                .dateDebut(jour.atTime(10, 0)).dateFin(jour.atTime(12, 0)).montantTotal(montant).build());

        putTarif(gerantToken, "SALLE_REUNION", 25, 120).andExpect(status().isOk());

        assertThat(reservationRepository.findById(reservation.getId()).orElseThrow().getMontantTotal())
                .isEqualByComparingTo("20.000");
        // Le nouveau tarif s'applique aux nouvelles réservations
        assertThat(tarifService.calculerMeilleurTarif(TypeSalle.SALLE_REUNION, 120).montant()).isEqualByComparingTo("50");
    }
}
