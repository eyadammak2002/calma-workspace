package calmaworkBE.integration;

import calmaworkBE.dao.SubscriptionPaymentRepository;
import calmaworkBE.dao.SubscriptionPlanRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.dao.UserSubscriptionRepository;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SubscriptionIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;

    private static final String PASSWORD = "motdepasse123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SubscriptionPlanRepository planRepository;
    @Autowired private UserSubscriptionRepository subscriptionRepository;
    @Autowired private SubscriptionPaymentRepository paymentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private String managerToken;
    private String memberToken;
    private String otherMemberToken;
    private String agentToken;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        userRepository.save(compte("gerant@calma.tn", "Gerant", Role.GERANT, null));
        userRepository.save(compte("inscrit@calma.tn", "Inscrit", Role.INSCRIT, Profil.DEVELOPPEUR));
        userRepository.save(compte("autre@calma.tn", "Autre", Role.INSCRIT, Profil.ETUDIANT));
        userRepository.save(compte("agent@calma.tn", "Agent", Role.AGENT_PAIEMENT, null));
        managerToken = login("gerant@calma.tn");
        memberToken = login("inscrit@calma.tn");
        otherMemberToken = login("autre@calma.tn");
        agentToken = login("agent@calma.tn");
    }

    @AfterEach
    void nettoyer() {
        paymentRepository.deleteAll();
        subscriptionRepository.deleteAll();
        planRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("Gestion, souscription et activation uniquement après confirmation par l’agent")
    void parcoursAbonnementManuel() throws Exception {
        String plan = """
                {"name":"Formule mensuelle","description":"Une formule de test","monthlyPrice":75,
                 "currency":"TND","includedHours":5,"discountPercentage":20,
                 "allowedRoomTypes":["SALLE_REUNION"],"maxReservations":8,
                 "terms":"Paiement manuel auprès de l’agent","active":true}
                """;
        String planBody = mockMvc.perform(post("/api/gerant/abonnements/plans")
                        .header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(plan))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Formule mensuelle"))
                .andReturn().getResponse().getContentAsString();
        long planId = jsonMapper.readTree(planBody).get("id").asLong();

        mockMvc.perform(post("/api/gerant/abonnements/plans")
                        .header("Authorization", memberToken)
                        .contentType(MediaType.APPLICATION_JSON).content(plan))
                .andExpect(status().isForbidden());

        String subscriptionBody = mockMvc.perform(post("/api/abonnements/me")
                        .header("Authorization", memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":" + planId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE_PAIEMENT"))
                .andExpect(jsonPath("$.payments[0].status").value("EN_ATTENTE"))
                .andReturn().getResponse().getContentAsString();
        long subscriptionId = jsonMapper.readTree(subscriptionBody).get("id").asLong();

        mockMvc.perform(post("/api/abonnements/me")
                        .header("Authorization", memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":" + planId + "}"))
                .andExpect(status().isBadRequest());
        assertThat(subscriptionRepository.count()).isEqualTo(1);

        mockMvc.perform(get("/api/paiements/abonnements/a-confirmer")
                        .header("Authorization", agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].subscriptionId").value(subscriptionId));

        String paymentBody = mockMvc.perform(post("/api/paiements/abonnements/"
                                + jsonMapper.readTree(subscriptionBody).get("payments").get(0).get("id").asLong()
                                + "/confirmer")
                        .header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"ESPECES\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAYE"))
                .andReturn().getResponse().getContentAsString();
        long paymentId = jsonMapper.readTree(paymentBody).get("id").asLong();

        assertThat(subscriptionRepository.findById(subscriptionId).orElseThrow().getStatus().name())
                .isEqualTo("ACTIF");
        mockMvc.perform(get("/api/abonnements/me").header("Authorization", memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACTIF"))
                .andExpect(jsonPath("$[0].usedIncludedHours").value(0.0));
        mockMvc.perform(get("/api/gerant/abonnements/statistiques")
                        .header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSubscribers").value(1))
                .andExpect(jsonPath("$.monthlyRevenue").value(75.0));
        mockMvc.perform(get("/api/gerant/abonnements/statistiques")
                        .queryParam("dateDebut", "2020-01-01")
                        .queryParam("dateFin", "2020-01-31")
                        .queryParam("planId", String.valueOf(planId))
                        .queryParam("status", "ACTIF")
                        .header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSubscribers").value(1))
                .andExpect(jsonPath("$.monthlyRevenue").value(0.0));
        mockMvc.perform(post("/api/paiements/abonnements/" + paymentId + "/confirmer")
                        .header("Authorization", agentToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"ESPECES\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/abonnements/me/paiements/" + paymentId + "/recu/pdf")
                        .header("Authorization", memberToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        mockMvc.perform(get("/api/abonnements/me/paiements/" + paymentId + "/recu/pdf")
                        .header("Authorization", otherMemberToken))
                .andExpect(status().isNotFound());
    }

    private User compte(String email, String nom, Role role, Profil profil) {
        return User.builder().nom(nom).prenom("Test").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD))
                .role(role).profil(profil).actif(true).build();
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }
}
