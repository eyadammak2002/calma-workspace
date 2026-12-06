package calmaworkBE.integration;

import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.RegleReservation;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.StatutReservation;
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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US13 : GET /api/salles/{id}/creneaux-valides et POST /api/reservations/validate-slot (base H2). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CreneauxIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private SalleRepository salleRepository;
    @Autowired
    private ReservationRepository reservationRepository;
    @Autowired
    private RegleReservationRepository regleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private final LocalDate jour = LocalDate.now().plusDays(7);
    private String inscritToken;
    private Salle atlas;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        User inscrit = userRepository.save(User.builder().nom("Nom").prenom("Prenom").email("inscrit@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.INSCRIT).profil(Profil.ETUDIANT).actif(true).build());
        userRepository.save(User.builder().nom("Nom").prenom("Prenom").email("gerant@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.GERANT).actif(true).build());
        inscritToken = login("inscrit@calma.tn");

        atlas = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(6).type(TypeSalle.SALLE_REUNION).build());
        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .heureOuverture(LocalTime.of(8, 0)).heureFermeture(LocalTime.of(12, 0))
                .dureeMaxMinutes(90).tempsBattementMinutes(15).build());
        // Réservation existante 10:00-11:00 et une annulée 08:00-09:00 (ignorée)
        reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas)
                .dateDebut(jour.atTime(10, 0)).dateFin(jour.atTime(11, 0)).build());
        reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas).statut(StatutReservation.ANNULEE)
                .dateDebut(jour.atTime(8, 0)).dateFin(jour.atTime(9, 0)).build());
    }

    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        regleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private ResultActions creneaux(String token, Long salleId, String date, int participants) throws Exception {
        var request = get("/api/salles/{id}/creneaux-valides", salleId)
                .param("date", date).param("participants", String.valueOf(participants));
        return mockMvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions validate(String debut, String fin, String type, Integer participants) throws Exception {
        return mockMvc.perform(post("/api/reservations/validate-slot").header("Authorization", inscritToken)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"salleId":%d,"date":"%s","heureDebut":"%s","heureFin":"%s","typeReservation":"%s","nombreParticipants":%s}
                        """.formatted(atlas.getId(), jour, debut, fin, type, participants)));
    }

    // ------------------------------------------------------------------ Test 1

    @Test
    @DisplayName("Test 1 - créneaux dans les horaires (08:00-12:00) et limités à la durée max (1 h 30) ; règles en métadonnées")
    void horairesEtDureeMax() throws Exception {
        creneaux(inscritToken, atlas.getId(), jour.toString(), 4)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salleNom").value("Salle Atlas"))
                .andExpect(jsonPath("$.date").value(jour.toString()))
                .andExpect(jsonPath("$.participants").value(4))
                .andExpect(jsonPath("$.regles.heureOuverture").value("08:00"))
                .andExpect(jsonPath("$.regles.heureFermeture").value("12:00"))
                .andExpect(jsonPath("$.regles.dureeMaxMinutes").value(90))
                .andExpect(jsonPath("$.regles.tempsBattementMinutes").value(15))
                .andExpect(jsonPath("$.creneaux[0].heureDebut").value("08:00"))
                // 08:00 : jusqu'à 09:30 (durée max), mais pas 10:00
                .andExpect(jsonPath("$.creneaux[0].heuresFin", contains("08:30", "09:00", "09:30")))
                .andExpect(jsonPath("$.creneaux[*].heuresFin[*]", everyItem(lessThanOrEqualTo("12:00"))));
    }

    // ------------------------------------------------------------------ Test 2

    @Test
    @DisplayName("Test 2 - battement de 15 min autour de 10:00-11:00 exclu ; la réservation annulée ne bloque rien")
    void battementExclu() throws Exception {
        creneaux(inscritToken, atlas.getId(), jour.toString(), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plagesLibres[0].heureDebut").value("08:00"))
                .andExpect(jsonPath("$.plagesLibres[0].heureFin").value("09:45"))
                .andExpect(jsonPath("$.plagesLibres[1].heureDebut").value("11:15"))
                .andExpect(jsonPath("$.plagesLibres[1].heureFin").value("12:00"))
                .andExpect(jsonPath("$.creneaux[*].heureDebut", hasItem("11:15")))
                .andExpect(jsonPath("$.creneaux[*].heureDebut", not(hasItem("10:00"))))
                .andExpect(jsonPath("$.creneaux[*].heureDebut", not(hasItem("11:00"))))
                .andExpect(jsonPath("$.creneaux[*].heuresFin[*]", not(hasItem("10:00"))))
                .andExpect(jsonPath("$.creneaux[*].heuresFin[*]", hasItem("09:45")));
    }

    // ------------------------------------------------------------------ Test 3

    @Test
    @DisplayName("Test 3 - 400 si la capacité de la salle est inférieure au nombre de participants")
    void capaciteInsuffisante() throws Exception {
        creneaux(inscritToken, atlas.getId(), jour.toString(), 7)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("participants"))
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("au maximum 6 personnes")));
        validate("08:00", "09:00", "GROUPE", 7)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("nombreParticipants"));
    }

    // ------------------------------------------------------------------ Autres cas GET

    @Test
    @DisplayName("400 date passée ou invalide, salle désactivée ; 404 salle inconnue ; 401 sans token ; 403 gérant")
    void erreurs() throws Exception {
        creneaux(inscritToken, atlas.getId(), LocalDate.now().minusDays(1).toString(), 1).andExpect(status().isBadRequest());
        creneaux(inscritToken, atlas.getId(), "2030-02-30", 1)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("date"));
        creneaux(inscritToken, 999_999L, jour.toString(), 1).andExpect(status().isNotFound());
        creneaux(null, atlas.getId(), jour.toString(), 1).andExpect(status().isUnauthorized());
        creneaux(login("gerant@calma.tn"), atlas.getId(), jour.toString(), 1).andExpect(status().isForbidden());

        atlas.setActif(false);
        salleRepository.save(atlas);
        creneaux(inscritToken, atlas.getId(), jour.toString(), 1).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ validate-slot

    @Test
    @DisplayName("validate-slot : 200 si réservable, 409 si battement non respecté, 400 si durée max dépassée ; rien n'est créé")
    void validateSlot() throws Exception {
        validate("08:00", "09:30", "GROUPE", 4)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valide").value(true))
                .andExpect(jsonPath("$.nombreParticipants").value(4))
                .andExpect(jsonPath("$.message", containsString("Créneau disponible")));
        validate("09:00", "09:50", "INDIVIDUELLE", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("temps de battement")));
        validate("08:00", "10:00", "INDIVIDUELLE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("creneau"));
        assertThat(reservationRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("Cohérence : chaque créneau proposé est accepté par validate-slot")
    void creneauxProposesTousValides() throws Exception {
        String body = creneaux(inscritToken, atlas.getId(), jour.toString(), 1)
                .andReturn().getResponse().getContentAsString();
        for (var c : jsonMapper.readTree(body).get("creneaux")) {
            for (var fin : c.get("heuresFin")) {
                validate(c.get("heureDebut").asString(), fin.asString(), "INDIVIDUELLE", null).andExpect(status().isOk());
            }
        }
    }
}
