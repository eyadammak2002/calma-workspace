package calmaworkBE.integration;

import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.RegleReservation;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.TypeSalle;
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

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US06 : API des règles de réservation par type de salle (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RegleReservationIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String REGLES = "/api/regles-reservation";
    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RegleReservationRepository regleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private String gerantToken;
    private String inscritToken;
    private String suiviToken;

    @BeforeEach
    void setUp() throws Exception {
        regleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        createUser("gerant@calma.tn", Role.GERANT, null);
        createUser("inscrit@calma.tn", Role.INSCRIT, Profil.ETUDIANT);
        createUser("suivi@calma.tn", Role.AGENT_SUIVI, null);
        gerantToken = login("gerant@calma.tn");
        inscritToken = login("inscrit@calma.tn");
        suiviToken = login("suivi@calma.tn");
    }

    private void createUser(String email, Role role, Profil profil) {
        userRepository.save(User.builder().nom("Nom").prenom("Prenom").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(role).profil(profil).actif(true).build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private static String regleJson(String ouverture, String fermeture, Object dureeMax, Object battement) {
        return """
                {"heureOuverture":%s,"heureFermeture":%s,"dureeMaxMinutes":%s,"tempsBattementMinutes":%s}
                """.formatted(ouverture == null ? "null" : "\"" + ouverture + "\"",
                fermeture == null ? "null" : "\"" + fermeture + "\"", dureeMax, battement);
    }

    // ------------------------------------------------------------------ GET

    @Test
    @DisplayName("GET : les 4 types de salle, avec les valeurs par défaut quand rien n'est paramétré")
    void listReturnsDefaults() throws Exception {
        mockMvc.perform(get(REGLES).header("Authorization", gerantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(TypeSalle.values().length)))
                .andExpect(jsonPath("$[*].typeSalle", containsInAnyOrder(
                        "SALLE_INDIVIDUELLE", "SALLE_REVISION", "SALLE_REUNION", "SALLE_FORMATION_GROUPE")))
                .andExpect(jsonPath("$[0].heureOuverture").value("08:00"))
                .andExpect(jsonPath("$[0].heureFermeture").value("20:00"))
                .andExpect(jsonPath("$[0].parDefaut").value(true));
    }

    @Test
    @DisplayName("GET : lecture autorisée à tout utilisateur connecté (inscrit, agent), 401 sans token")
    void readAllowedToAuthenticatedUsers() throws Exception {
        mockMvc.perform(get(REGLES).header("Authorization", inscritToken)).andExpect(status().isOk());
        mockMvc.perform(get(REGLES + "/SALLE_REUNION").header("Authorization", suiviToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.typeSalle").value("SALLE_REUNION"));
        mockMvc.perform(get(REGLES)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ Test 1 : enregistrement valide

    @Test
    @DisplayName("Test 1 - le gérant enregistre horaires, durée max et battement ; un 2e PUT met à jour sans doublon")
    void gerantUpsertsRule() throws Exception {
        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("08:30", "19:00", 240, 15)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.typeSalle").value("SALLE_REUNION"))
                .andExpect(jsonPath("$.typeLibelle").value("Salle de réunion"))
                .andExpect(jsonPath("$.heureOuverture").value("08:30"))
                .andExpect(jsonPath("$.heureFermeture").value("19:00"))
                .andExpect(jsonPath("$.dureeMaxMinutes").value(240))
                .andExpect(jsonPath("$.tempsBattementMinutes").value(15))
                .andExpect(jsonPath("$.parDefaut").value(false))
                .andExpect(jsonPath("$.updatedAt").exists());

        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("09:00", "18:00", 120, 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tempsBattementMinutes").value(0));

        assertThat(regleRepository.count()).isEqualTo(1);
        RegleReservation saved = regleRepository.findByTypeSalle(TypeSalle.SALLE_REUNION).orElseThrow();
        assertThat(saved.getHeureOuverture()).isEqualTo(LocalTime.of(9, 0));
        assertThat(saved.getDureeMaxMinutes()).isEqualTo(120);

        mockMvc.perform(get(REGLES).header("Authorization", inscritToken))
                .andExpect(jsonPath("$[?(@.typeSalle == 'SALLE_REUNION')].parDefaut").value(false))
                .andExpect(jsonPath("$[?(@.typeSalle == 'SALLE_INDIVIDUELLE')].parDefaut").value(true));
    }

    // ------------------------------------------------------------------ Test 2 : rejets 400

    @Test
    @DisplayName("Test 2 - 400 si heureOuverture >= heureFermeture")
    void rejectsOpeningNotBeforeClosing() throws Exception {
        for (String[] horaires : new String[][]{{"20:00", "08:00"}, {"10:00", "10:00"}}) {
            mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                            .contentType(MediaType.APPLICATION_JSON).content(regleJson(horaires[0], horaires[1], 60, 15)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("heureFermeture"));
        }
        assertThat(regleRepository.count()).isZero();
    }

    @Test
    @DisplayName("Test 2 - 400 si tempsBattementMinutes < 0")
    void rejectsNegativeBuffer() throws Exception {
        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("08:00", "20:00", 60, -1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("tempsBattementMinutes"));
        assertThat(regleRepository.count()).isZero();
    }

    @Test
    @DisplayName("400 : durée max nulle ou > amplitude, format d'heure invalide, champs manquants, type inconnu")
    void otherValidationErrors() throws Exception {
        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("08:00", "20:00", 0, 15)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("dureeMaxMinutes"));
        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("08:00", "10:00", 180, 15)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("dureeMaxMinutes"));
        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("8h", "25:00", 60, 15)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("heureOuverture", "heureFermeture")));
        mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", hasSize(4)));
        mockMvc.perform(put(REGLES + "/AMPHI").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(regleJson("08:00", "20:00", 60, 15)))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ 403

    @Test
    @DisplayName("Écriture réservée au gérant : 403 pour un inscrit ou un agent, rien en base")
    void writeForbiddenForNonGerant() throws Exception {
        for (String token : new String[]{inscritToken, suiviToken}) {
            mockMvc.perform(put(REGLES + "/SALLE_REUNION").header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content(regleJson("08:00", "20:00", 60, 15)))
                    .andExpect(status().isForbidden());
        }
        assertThat(regleRepository.count()).isZero();
    }
}
