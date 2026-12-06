package calmaworkBE.integration;

import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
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

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tableau de bord du gérant : chiffres calculés sur les données réelles (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GerantDashboardIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String URL = "/api/gerant/dashboard";
    private static final String PASSWORD = "motdepasse123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private RegleReservationRepository regleRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JsonMapper jsonMapper;

    private String gerantToken;
    private String inscritToken;

    @BeforeEach
    void setUp() throws Exception {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        regleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        createUser("gerant@calma.tn", Role.GERANT, null, true);
        createUser("inscrit@calma.tn", Role.INSCRIT, Profil.ETUDIANT, true);
        createUser("suivi@calma.tn", Role.AGENT_SUIVI, null, true);
        createUser("paiement@calma.tn", Role.AGENT_PAIEMENT, null, false);
        gerantToken = login("gerant@calma.tn");
        inscritToken = login("inscrit@calma.tn");
    }

    private void createUser(String email, Role role, Profil profil, boolean actif) {
        userRepository.save(User.builder().nom("Nom").prenom("Prenom").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(role).profil(profil).actif(actif).build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private Salle salle(String nom, boolean actif) {
        return salleRepository.save(Salle.builder().nom(nom).capacite(10).type(TypeSalle.SALLE_REUNION).actif(actif).build());
    }

    @Test
    @DisplayName("Compteurs réels : agents (hors gérant et inscrits), salles, réservations, occupation du jour")
    void realCounters() throws Exception {
        Salle atlas = salle("Atlas", true);
        salle("Brume", true);
        salle("Ancienne", false);
        LocalDateTime aujourdhui = LocalDate.now().atTime(10, 0);
        reservationRepository.save(Reservation.builder().salle(atlas).dateDebut(aujourdhui).dateFin(aujourdhui.plusHours(2)).build());

        mockMvc.perform(get(URL).header("Authorization", gerantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agents.total").value(2))
                .andExpect(jsonPath("$.agents.actifs").value(1))
                .andExpect(jsonPath("$.salles.total").value(3))
                .andExpect(jsonPath("$.salles.actifs").value(2))
                .andExpect(jsonPath("$.reservations.total").value(1))
                .andExpect(jsonPath("$.reservations.ceMois").value(1))
                .andExpect(jsonPath("$.reservations.enAttente").value(nullValue()))
                .andExpect(jsonPath("$.occupation.sallesActives").value(2))
                .andExpect(jsonPath("$.occupation.sallesOccupees").value(1))
                .andExpect(jsonPath("$.occupation.sallesDisponibles").value(1))
                .andExpect(jsonPath("$.occupation.taux").value(50))
                .andExpect(jsonPath("$.activites[*].type", hasItem("RESERVATION")))
                .andExpect(jsonPath("$.activites[*].message", hasItem("Salle ajoutée : Atlas")))
                .andExpect(jsonPath("$.activites[*].message", hasItem("Nouvel agent ajouté : Prenom Nom")));
    }

    @Test
    @DisplayName("Évolution : 7 points par jour, 30 points par jour, 13 points par semaine ; le jour J est compté")
    void evolutionPeriods() throws Exception {
        Salle atlas = salle("Atlas", true);
        LocalDateTime aujourdhui = LocalDate.now().atTime(9, 0);
        reservationRepository.save(Reservation.builder().salle(atlas).dateDebut(aujourdhui).dateFin(aujourdhui.plusHours(1)).build());

        mockMvc.perform(get(URL).header("Authorization", gerantToken))
                .andExpect(jsonPath("$.evolution.periode").value("7J"))
                .andExpect(jsonPath("$.evolution.points", hasSize(7)))
                .andExpect(jsonPath("$.evolution.points[6].reservations").value(1));
        mockMvc.perform(get(URL).param("periode", "30J").header("Authorization", gerantToken))
                .andExpect(jsonPath("$.evolution.points", hasSize(30)));
        mockMvc.perform(get(URL).param("periode", "3M").header("Authorization", gerantToken))
                .andExpect(jsonPath("$.evolution.granularite").value("SEMAINE"))
                .andExpect(jsonPath("$.evolution.points", hasSize(13)))
                .andExpect(jsonPath("$.evolution.points[12].reservations").value(1));
    }

    @Test
    @DisplayName("Aucune salle active : taux d'occupation null (pas de faux 0 %)")
    void noActiveRoom() throws Exception {
        mockMvc.perform(get(URL).header("Authorization", gerantToken))
                .andExpect(jsonPath("$.occupation.taux").value(nullValue()));
    }

    @Test
    @DisplayName("Période inconnue : 400 ; autre rôle : 403 ; sans token : 401")
    void errorsAndSecurity() throws Exception {
        mockMvc.perform(get(URL).param("periode", "1AN").header("Authorization", gerantToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("periode"));
        mockMvc.perform(get(URL).header("Authorization", inscritToken)).andExpect(status().isForbidden());
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }
}
