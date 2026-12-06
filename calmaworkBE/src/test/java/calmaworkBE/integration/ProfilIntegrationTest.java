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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Extension 10 : GET / PUT /api/users/me et PATCH /api/users/me/password (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfilIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String ME = "/api/users/me";
    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private String inscritToken;
    private String suiviToken;

    @BeforeEach
    void setUp() throws Exception {
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        createUser("inscrit@calma.tn", "Ben Ali", Role.INSCRIT, Profil.ETUDIANT);
        createUser("autre@calma.tn", "Autre", Role.INSCRIT, Profil.DEVELOPPEUR);
        createUser("suivi@calma.tn", "Agent", Role.AGENT_SUIVI, null);
        inscritToken = login("inscrit@calma.tn", PASSWORD);
        suiviToken = login("suivi@calma.tn", PASSWORD);
    }

    private void createUser(String email, String nom, Role role, Profil profil) {
        userRepository.save(User.builder().nom(nom).prenom("Prenom").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(role).profil(profil).actif(true).build());
    }

    private String login(String email, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private ResultActions putMe(String token, String json) throws Exception {
        var request = put(ME).contentType(MediaType.APPLICATION_JSON).content(json);
        return mockMvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private static String profilJson(String nom, String prenom, String email, String profil) {
        return """
                {"nom":%s,"prenom":%s,"email":%s,"profil":%s}
                """.formatted(q(nom), q(prenom), q(email), q(profil));
    }

    private static String q(String v) {
        return v == null ? "null" : "\"" + v + "\"";
    }

    // ------------------------------------------------------------------ GET

    @Test
    @DisplayName("GET : informations du compte connecté, sans aucun champ de mot de passe")
    void getMonProfil() throws Exception {
        mockMvc.perform(get(ME).header("Authorization", inscritToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nom").value("Ben Ali"))
                .andExpect(jsonPath("$.email").value("inscrit@calma.tn"))
                .andExpect(jsonPath("$.profil").value("ETUDIANT"))
                .andExpect(jsonPath("$.role").value("INSCRIT"))
                .andExpect(jsonPath("$.motDePasse").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    // ------------------------------------------------------------------ Test 1 : mise à jour réussie

    @Test
    @DisplayName("Test 1 - PUT : nom, prénom et profil mis à jour (200), même email : pas de nouveau token")
    void updateSansChangementEmail() throws Exception {
        putMe(inscritToken, profilJson("  Trabelsi ", "Sami", "inscrit@calma.tn", "ENTREPRENEUR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Vos informations ont été mises à jour."))
                .andExpect(jsonPath("$.user.nom").value("Trabelsi"))
                .andExpect(jsonPath("$.user.prenom").value("Sami"))
                .andExpect(jsonPath("$.user.profil").value("ENTREPRENEUR"))
                .andExpect(jsonPath("$.user.role").value("INSCRIT"))
                .andExpect(jsonPath("$.session").doesNotExist());

        User saved = userRepository.findByEmail("inscrit@calma.tn").orElseThrow();
        assertThat(saved.getNom()).isEqualTo("Trabelsi");
        assertThat(saved.getProfil()).isEqualTo(Profil.ENTREPRENEUR);
        // L'ancien token reste valide
        mockMvc.perform(get(ME).header("Authorization", inscritToken)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Test 1 - PUT : changement d'email -> nouveau token ; l'ancien est révoqué")
    void updateAvecChangementEmail() throws Exception {
        String body = putMe(inscritToken, profilJson("Ben Ali", "Prenom", "Nouveau@Calma.tn", "ETUDIANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("nouveau@calma.tn"))
                .andExpect(jsonPath("$.session.token").isString())
                .andReturn().getResponse().getContentAsString();
        String nouveauToken = "Bearer " + jsonMapper.readTree(body).get("session").get("token").asString();

        mockMvc.perform(get(ME).header("Authorization", inscritToken)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ME).header("Authorization", nouveauToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("nouveau@calma.tn"));
        login("nouveau@calma.tn", PASSWORD);
    }

    @Test
    @DisplayName("Agent : modifie ses informations sans profil ; son rôle ne change pas")
    void agentSansProfil() throws Exception {
        putMe(suiviToken, profilJson("Agent", "Modifié", "suivi@calma.tn", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("AGENT_SUIVI"))
                .andExpect(jsonPath("$.user.profil").doesNotExist());
        putMe(suiviToken, profilJson("Agent", "Modifié", "suivi@calma.tn", "DEVELOPPEUR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("profil"));
    }

    // ------------------------------------------------------------------ Test 2 : email déjà pris

    @Test
    @DisplayName("Test 2 - PUT : 409 si l'email appartient à un autre compte (casse ignorée), rien n'est modifié")
    void emailDejaUtilise() throws Exception {
        putMe(inscritToken, profilJson("Nouveau nom", "Prenom", "AUTRE@calma.tn", "ETUDIANT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"));

        assertThat(userRepository.findByEmail("inscrit@calma.tn").orElseThrow().getNom()).isEqualTo("Ben Ali");
    }

    // ------------------------------------------------------------------ Validation 400

    @Test
    @DisplayName("PUT : 400 si champs vides, email invalide, profil manquant (inscrit) ou rôle envoyé")
    void validation() throws Exception {
        putMe(inscritToken, profilJson(" ", "", "pas-un-email", "ETUDIANT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.length()").value(3));
        putMe(inscritToken, profilJson("Nom", "Prenom", "inscrit@calma.tn", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("profil"));
        putMe(inscritToken, """
                {"nom":"Nom","prenom":"Prenom","email":"inscrit@calma.tn","profil":"ETUDIANT","role":"GERANT"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("role"));
        assertThat(userRepository.findByEmail("inscrit@calma.tn").orElseThrow().getRole()).isEqualTo(Role.INSCRIT);
    }

    // ------------------------------------------------------------------ Test 3 : non authentifié

    @Test
    @DisplayName("Test 3 - 401 sans token (GET, PUT, PATCH password) ou avec un token invalide")
    void nonAuthentifie() throws Exception {
        mockMvc.perform(get(ME)).andExpect(status().isUnauthorized());
        putMe(null, profilJson("Nom", "Prenom", "x@calma.tn", "ETUDIANT")).andExpect(status().isUnauthorized());
        mockMvc.perform(patch(ME + "/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ancienMotDePasse\":\"a\",\"nouveauMotDePasse\":\"bbbbbbbb\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(ME).header("Authorization", "Bearer faux.token.jwt")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ Mot de passe

    @Test
    @DisplayName("PATCH password : 400 si l'actuel est faux ou si le nouveau est trop court ; 204 sinon")
    void changementMotDePasse() throws Exception {
        mockMvc.perform(patch(ME + "/password").header("Authorization", inscritToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ancienMotDePasse\":\"mauvais\",\"nouveauMotDePasse\":\"nouveau-mdp-123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("ancienMotDePasse"));
        mockMvc.perform(patch(ME + "/password").header("Authorization", inscritToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ancienMotDePasse\":\"%s\",\"nouveauMotDePasse\":\"court\"}".formatted(PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("nouveauMotDePasse"));

        mockMvc.perform(patch(ME + "/password").header("Authorization", inscritToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ancienMotDePasse\":\"%s\",\"nouveauMotDePasse\":\"nouveau-mdp-123\"}".formatted(PASSWORD)))
                .andExpect(status().isNoContent());

        login("inscrit@calma.tn", "nouveau-mdp-123");
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"inscrit@calma.tn\",\"motDePasse\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isUnauthorized());
    }
}
