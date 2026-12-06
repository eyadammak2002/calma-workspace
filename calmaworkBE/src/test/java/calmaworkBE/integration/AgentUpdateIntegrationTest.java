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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Modification des informations d'un agent par le gérant (PUT /api/gerant/agents/{id}). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AgentUpdateIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String PASSWORD = "motdepasse123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private String gerantToken;
    private String inscritToken;
    private User agent;

    @BeforeEach
    void setUp() throws Exception {
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        create("gerant@calma.tn", Role.GERANT, null);
        create("inscrit@calma.tn", Role.INSCRIT, Profil.ETUDIANT);
        create("autre@calma.tn", Role.AGENT_PAIEMENT, null);
        agent = create("agent@calma.tn", Role.AGENT_SUIVI, null);
        gerantToken = login("gerant@calma.tn");
        inscritToken = login("inscrit@calma.tn");
    }

    private User create(String email, Role role, Profil profil) {
        return userRepository.save(User.builder().nom("Nom").prenom("Prenom").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(role).profil(profil).actif(true).build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private static String json(String email, String role) {
        return "{\"nom\":\"Dupont\",\"prenom\":\"Marie\",\"email\":\"%s\",\"role\":\"%s\"}".formatted(email, role);
    }

    @Test
    @DisplayName("Le gérant modifie nom, prénom, email (normalisé) et rôle ; mot de passe et statut inchangés")
    void updatesAgent() throws Exception {
        String hashBefore = agent.getMotDePasse();
        mockMvc.perform(put("/api/gerant/agents/" + agent.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json("Marie@Calma.TN", "AGENT_PAIEMENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nom").value("Dupont"))
                .andExpect(jsonPath("$.email").value("marie@calma.tn"))
                .andExpect(jsonPath("$.role").value("AGENT_PAIEMENT"))
                .andExpect(jsonPath("$.actif").value(true));

        User saved = userRepository.findById(agent.getId()).orElseThrow();
        assertThat(saved.getMotDePasse()).isEqualTo(hashBefore);
        assertThat(saved.getPrenom()).isEqualTo("Marie");
    }

    @Test
    @DisplayName("Email d'un autre compte : 409 ; rôle GERANT : 400 ; id gérant / inconnu : 404 ; inscrit : 403")
    void errors() throws Exception {
        mockMvc.perform(put("/api/gerant/agents/" + agent.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json("autre@calma.tn", "AGENT_SUIVI")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"));
        mockMvc.perform(put("/api/gerant/agents/" + agent.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json("x@calma.tn", "GERANT")))
                .andExpect(status().isBadRequest());
        Long gerantId = userRepository.findByEmail("gerant@calma.tn").orElseThrow().getId();
        mockMvc.perform(put("/api/gerant/agents/" + gerantId).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json("x@calma.tn", "AGENT_SUIVI")))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/gerant/agents/" + agent.getId()).header("Authorization", inscritToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json("x@calma.tn", "AGENT_SUIVI")))
                .andExpect(status().isForbidden());
    }
}
