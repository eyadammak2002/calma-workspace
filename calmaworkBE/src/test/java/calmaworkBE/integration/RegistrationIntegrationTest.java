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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Test de bout en bout : contrôleur -> service -> JPA (H2 en mémoire). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RegistrationIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String URL = "/api/auth/register";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void clean() {
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    private static String body(String email, String profil) {
        return """
                {"nom":"Ben Salah","prenom":"Amine","email":"%s","motDePasse":"motdepasse123","profil":"%s"}
                """.formatted(email, profil);
    }

    @Test
    @DisplayName("CA1 + CA4 - inscription : compte persisté avec le profil choisi, le rôle INSCRIT et un mot de passe haché")
    void register_persistsUser() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("Amine@Example.com", "ENTREPRENEUR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profil").value("ENTREPRENEUR"))
                .andExpect(jsonPath("$.role").value("INSCRIT"))
                .andExpect(jsonPath("$.dateCreation").exists())
                .andExpect(jsonPath("$.motDePasse").doesNotExist());

        User saved = userRepository.findByEmail("amine@example.com").orElseThrow();
        assertThat(saved.getProfil()).isEqualTo(Profil.ENTREPRENEUR);
        assertThat(saved.getRole()).isEqualTo(Role.INSCRIT);
        assertThat(saved.getDateCreation()).isNotNull();
        assertThat(saved.getMotDePasse()).isNotEqualTo("motdepasse123");
        assertThat(passwordEncoder.matches("motdepasse123", saved.getMotDePasse())).isTrue();
    }

    @Test
    @DisplayName("CA3 - un second compte avec le même email (même casse différente) est refusé en 409")
    void register_sameEmailTwice_returns409() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("amine@example.com", "ETUDIANT")))
                .andExpect(status().isCreated());

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("AMINE@example.com", "DEVELOPPEUR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"));

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("US03 - l'inscription publique refuse tout rôle autre qu'INSCRIT, même envoyé par le client")
    void register_rejectsAnyRoleOtherThanInscrit() throws Exception {
        for (String role : new String[]{"GERANT", "AGENT_SUIVI", "AGENT_PAIEMENT", "ADMIN", "inscrit"}) {
            mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                            {"nom":"Ben Salah","prenom":"Amine","email":"pirate@example.com","motDePasse":"motdepasse123",
                             "profil":"ETUDIANT","role":"%s"}
                            """.formatted(role)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("role"));
        }

        assertThat(userRepository.count()).isZero();
    }

    @Test
    @DisplayName("US03 - un rôle INSCRIT explicite est accepté et le compte reste INSCRIT, actif, avec son profil")
    void register_acceptsExplicitInscrit() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"nom":"Ben Salah","prenom":"Amine","email":"ok@example.com","motDePasse":"motdepasse123",
                         "profil":"ETUDIANT","role":"INSCRIT"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("INSCRIT"));

        User saved = userRepository.findByEmail("ok@example.com").orElseThrow();
        assertThat(saved.getRole()).isEqualTo(Role.INSCRIT);
        assertThat(saved.isActif()).isTrue();
        assertThat(saved.getProfil()).isEqualTo(Profil.ETUDIANT);
    }

    @Test
    @DisplayName("CA2 - une requête invalide ne crée aucun compte")
    void register_invalid_createsNothing() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"x\"}"))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.count()).isZero();
    }
}
