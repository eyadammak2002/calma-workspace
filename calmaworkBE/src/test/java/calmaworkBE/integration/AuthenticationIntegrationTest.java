package calmaworkBE.integration;

import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Parcours complet inscription -> connexion -> accès protégé -> déconnexion, contre H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthenticationIntegrationTest.RoleProtectedController.class)
class AuthenticationIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    /** Simule ce que fera US03 : une route réservée au rôle GERANT via @PreAuthorize. */
    @RestController
    static class RoleProtectedController {
        @GetMapping("/api/test/gerant-only")
        @PreAuthorize("hasRole('GERANT')")
        String gerantOnly() {
            return "ok";
        }
    }

    private static final String EMAIL = "amine@example.com";
    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void setUp() throws Exception {
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"nom":"Ben Salah","prenom":"Amine","email":"%s","motDePasse":"%s","profil":"DEVELOPPEUR"}
                        """.formatted(EMAIL, PASSWORD)))
                .andExpect(status().isCreated());
    }

    private String loginBody(String email, String password) {
        return "{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, password);
    }

    private String login() throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return jsonMapper.readTree(body).get("token").asString();
    }

    @Test
    @DisplayName("CA1 - connexion avec des identifiants valides : JWT + infos minimales, jamais le mot de passe")
    void login_withValidCredentials() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("AMINE@example.com", PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.nom").value("Ben Salah"))
                .andExpect(jsonPath("$.user.profil").value("DEVELOPPEUR"))
                .andExpect(jsonPath("$.user.role").value("INSCRIT"))
                .andExpect(content().string(not(containsString(PASSWORD))))
                .andExpect(content().string(not(containsString("$2"))));
    }

    @Test
    @DisplayName("CA2 - mot de passe incorrect et email inconnu : 401 avec exactement la même réponse")
    void login_wrongPasswordAndUnknownEmail_areIndistinguishable() throws Exception {
        String wrongPassword = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(EMAIL, "mauvais-mot-de-passe")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email ou mot de passe incorrect"))
                .andReturn().getResponse().getContentAsString();

        String unknownEmail = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("inconnu@example.com", PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email ou mot de passe incorrect"))
                .andReturn().getResponse().getContentAsString();

        // Seul l'horodatage peut différer
        org.assertj.core.api.Assertions.assertThat(strip(wrongPassword)).isEqualTo(strip(unknownEmail));
    }

    private static String strip(String json) {
        return json.replaceAll("\"timestamp\":\"[^\"]*\"", "");
    }

    @Test
    @DisplayName("CA4 - sans token, une route protégée est refusée ; avec un token, elle est accessible")
    void protectedRoute_requiresToken() throws Exception {
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + login()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nom").value("Ben Salah"));
    }

    @Test
    @DisplayName("CA3 - après la déconnexion, le même token est refusé partout (401)")
    void logout_terminatesSession() throws Exception {
        String token = login();
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("CA3 - la déconnexion ne révoque que le token présenté : une autre session reste valide")
    void logout_onlyRevokesPresentedToken() throws Exception {
        String tokenA = login();
        String tokenB = login();

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenB)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("US03 - les autorités viennent du rôle : INSCRIT reçoit 403 sur une route @PreAuthorize GERANT, GERANT passe")
    void methodSecurity_usesRoleAuthorities() throws Exception {
        mockMvc.perform(get("/api/test/gerant-only")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/test/gerant-only").header("Authorization", "Bearer " + login()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        User user = userRepository.findByEmail(EMAIL).orElseThrow();
        user.setRole(Role.GERANT);
        userRepository.save(user);

        mockMvc.perform(get("/api/test/gerant-only").header("Authorization", "Bearer " + login()))
                .andExpect(status().isOk());
    }
}
