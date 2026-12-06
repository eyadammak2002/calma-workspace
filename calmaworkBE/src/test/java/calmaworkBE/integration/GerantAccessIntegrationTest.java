package calmaworkBE.integration;

import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US03 : création des agents par le gérant et cloisonnement des fonctions par rôle (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GerantAccessIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String AGENTS = "/api/gerant/agents";
    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private String gerantToken;
    private String suiviToken;
    private String paiementToken;
    private String inscritToken;

    @BeforeEach
    void setUp() throws Exception {
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        createUser("gerant@calma.tn", Role.GERANT, null);
        createUser("suivi@calma.tn", Role.AGENT_SUIVI, null);
        createUser("paiement@calma.tn", Role.AGENT_PAIEMENT, null);
        createUser("inscrit@calma.tn", Role.INSCRIT, Profil.ETUDIANT);
        gerantToken = login("gerant@calma.tn");
        suiviToken = login("suivi@calma.tn");
        paiementToken = login("paiement@calma.tn");
        inscritToken = login("inscrit@calma.tn");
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

    private static String agentJson(String email, String role) {
        return """
                {"nom":"Trabelsi","prenom":"Sami","email":"%s","motDePasse":"temporaire123","role":%s}
                """.formatted(email, role == null ? "null" : "\"" + role + "\"");
    }

    // ------------------------------------------------------------------ CA1 : le gérant crée un agent

    @Test
    @DisplayName("CA1 - le gérant crée un agent de suivi : 201, sans mot de passe, sans profil, en base")
    void gerantCreatesSuiviAgent() throws Exception {
        mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                        .content(agentJson("Sami@Calma.tn", "AGENT_SUIVI")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("AGENT_SUIVI"))
                .andExpect(jsonPath("$.actif").value(true))
                .andExpect(jsonPath("$.email").value("sami@calma.tn"))
                .andExpect(jsonPath("$.motDePasse").doesNotExist())
                .andExpect(content().string(not(containsString("temporaire123"))))
                .andExpect(content().string(not(containsString("$2"))));

        User saved = userRepository.findByEmail("sami@calma.tn").orElseThrow();
        assertThat(saved.getRole()).isEqualTo(Role.AGENT_SUIVI);
        assertThat(saved.getProfil()).isNull();
        assertThat(saved.isActif()).isTrue();
        assertThat(passwordEncoder.matches("temporaire123", saved.getMotDePasse())).isTrue();
    }

    @Test
    @DisplayName("CA1 - le gérant crée un agent de paiement, qui peut ensuite se connecter avec son mot de passe temporaire")
    void gerantCreatesPaiementAgentWhoCanLogin() throws Exception {
        mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                        .content(agentJson("nouveau@calma.tn", "AGENT_PAIEMENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("AGENT_PAIEMENT"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nouveau@calma.tn\",\"motDePasse\":\"temporaire123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("AGENT_PAIEMENT"))
                .andExpect(jsonPath("$.user.profil").doesNotExist());
    }

    @Test
    @DisplayName("Un email déjà utilisé est refusé en 409")
    void duplicateEmailReturns409() throws Exception {
        mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                        .content(agentJson("suivi@calma.tn", "AGENT_SUIVI")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"));
    }

    @Test
    @DisplayName("Champs invalides : 400 avec les erreurs par champ")
    void invalidFieldsReturn400() throws Exception {
        mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field",
                        containsInAnyOrder("nom", "prenom", "email", "motDePasse", "role")));

        mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nom\":\"A\",\"prenom\":\"B\",\"email\":\"pas-un-email\",\"motDePasse\":\"court\",\"role\":\"AGENT_SUIVI\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", hasSize(2)));
    }

    // ------------------------------------------------------------------ CA3 : pas de gérant via l'API

    @Test
    @DisplayName("Le gérant ne peut pas créer un autre gérant (ni un inscrit) par cette API : 400, rien en base")
    void gerantCannotCreateGerantOrInscrit() throws Exception {
        long before = userRepository.count();

        for (String role : new String[]{"GERANT", "INSCRIT"}) {
            mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                            .content(agentJson("intrus@calma.tn", role)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("role"));
        }
        mockMvc.perform(post(AGENTS).header("Authorization", gerantToken).contentType(MediaType.APPLICATION_JSON)
                        .content(agentJson("intrus@calma.tn", "ADMIN")))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.count()).isEqualTo(before);
        assertThat(userRepository.findByEmail("intrus@calma.tn")).isEmpty();
    }

    // ------------------------------------------------------------------ liste

    @Test
    @DisplayName("La liste ne contient que les agents (pas le gérant ni les inscrits), sans mot de passe")
    void listContainsOnlyAgents() throws Exception {
        mockMvc.perform(get(AGENTS).header("Authorization", gerantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].email", containsInAnyOrder("suivi@calma.tn", "paiement@calma.tn")))
                .andExpect(jsonPath("$[*].actif", containsInAnyOrder(true, true)))
                .andExpect(content().string(not(containsString("motDePasse"))));
    }

    // ------------------------------------------------------------------ CA3 : 401 / 403 sur les fonctions du gérant

    @Test
    @DisplayName("CA3 - sans token : 401 sur toutes les routes du gérant")
    void gerantRoutesRequireToken() throws Exception {
        mockMvc.perform(get(AGENTS)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(AGENTS).contentType(MediaType.APPLICATION_JSON).content(agentJson("x@y.tn", "AGENT_SUIVI")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch(AGENTS + "/1").contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("CA3 - un agent de suivi, un agent de paiement et un inscrit reçoivent 403 sur les fonctions du gérant")
    void nonGerantGets403OnGerantRoutes() throws Exception {
        for (String token : new String[]{suiviToken, paiementToken, inscritToken}) {
            mockMvc.perform(get(AGENTS).header("Authorization", token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(post(AGENTS).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                            .content(agentJson("x@y.tn", "AGENT_SUIVI")))
                    .andExpect(status().isForbidden());
            mockMvc.perform(patch(AGENTS + "/1").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"actif\":false}"))
                    .andExpect(status().isForbidden());
        }
        assertThat(userRepository.findByEmail("x@y.tn")).isEmpty();
    }

    // ------------------------------------------------------------------ CA2 : chaque agent n'accède qu'à son rôle

    @Test
    @DisplayName("CA2 - l'agent de suivi accède à la zone suivi, pas à la zone paiement")
    void suiviAgentOnlyAccessesSuiviZone() throws Exception {
        mockMvc.perform(get("/api/suivi/ping").header("Authorization", suiviToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zone").value("suivi"));
        mockMvc.perform(get("/api/paiement/ping").header("Authorization", suiviToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CA2 - l'agent de paiement accède à la zone paiement, pas à la zone suivi")
    void paiementAgentOnlyAccessesPaiementZone() throws Exception {
        mockMvc.perform(get("/api/paiement/ping").header("Authorization", paiementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zone").value("paiement"));
        mockMvc.perform(get("/api/suivi/ping").header("Authorization", paiementToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CA2 - un inscrit n'accède à aucune zone d'agent, et sans token c'est 401")
    void inscritAndAnonymousCannotAccessAgentZones() throws Exception {
        mockMvc.perform(get("/api/suivi/ping").header("Authorization", inscritToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/paiement/ping").header("Authorization", inscritToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/suivi/ping")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/paiement/ping")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Le gérant n'a pas accès aux zones des agents (cloisonnement strict)")
    void gerantCannotAccessAgentZones() throws Exception {
        mockMvc.perform(get("/api/suivi/ping").header("Authorization", gerantToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/paiement/ping").header("Authorization", gerantToken)).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ activation / désactivation

    @Test
    @DisplayName("Un agent désactivé ne peut plus se connecter (même message générique) ; réactivé, il le peut")
    void deactivatedAgentCannotLogin() throws Exception {
        Long id = userRepository.findByEmail("suivi@calma.tn").orElseThrow().getId();

        mockMvc.perform(patch(AGENTS + "/" + id).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actif").value(false));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"suivi@calma.tn\",\"motDePasse\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email ou mot de passe incorrect"));

        mockMvc.perform(patch(AGENTS + "/" + id).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":true}"))
                .andExpect(jsonPath("$.actif").value(true));
        login("suivi@calma.tn");
    }

    @Test
    @DisplayName("Le token d'un agent désactivé est refusé immédiatement, sans attendre son expiration")
    void deactivatedAgentExistingTokenIsRejected() throws Exception {
        mockMvc.perform(get("/api/suivi/ping").header("Authorization", suiviToken)).andExpect(status().isOk());
        Long id = userRepository.findByEmail("suivi@calma.tn").orElseThrow().getId();

        mockMvc.perform(patch(AGENTS + "/" + id).header("Authorization", gerantToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}")).andExpect(status().isOk());

        mockMvc.perform(get("/api/suivi/ping").header("Authorization", suiviToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PATCH : id inconnu, gérant ou inscrit -> 404 ; corps invalide -> 400 ; id non numérique -> 400")
    void patchEdgeCases() throws Exception {
        Long gerantId = userRepository.findByEmail("gerant@calma.tn").orElseThrow().getId();
        Long inscritId = userRepository.findByEmail("inscrit@calma.tn").orElseThrow().getId();
        Long agentId = userRepository.findByEmail("suivi@calma.tn").orElseThrow().getId();

        for (Long id : new Long[]{9999L, gerantId, inscritId}) {
            mockMvc.perform(patch(AGENTS + "/" + id).header("Authorization", gerantToken)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}"))
                    .andExpect(status().isNotFound());
        }
        assertThat(userRepository.findById(gerantId).orElseThrow().isActif()).isTrue();

        mockMvc.perform(patch(AGENTS + "/" + agentId).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch(AGENTS + "/abc").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}"))
                .andExpect(status().isBadRequest());
    }
}
