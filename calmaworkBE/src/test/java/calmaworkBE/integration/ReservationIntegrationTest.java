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
import calmaworkBE.entities.enums.StatutPaiement;
import calmaworkBE.entities.enums.StatutReservation;
import calmaworkBE.entities.enums.TypeReservation;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US09 : POST /api/reservations (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReservationIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String RESERVATIONS = "/api/reservations";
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
    @Autowired
    private TransactionTemplate tx;

    /** Toujours dans le futur, quel que soit le jour d'exécution. */
    private final LocalDate jour = LocalDate.now().plusDays(7);
    private String inscritToken;
    private String gerantToken;
    private User inscrit;
    private Salle atlas;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        inscrit = createUser("inscrit@calma.tn", Role.INSCRIT, Profil.ETUDIANT);
        createUser("gerant@calma.tn", Role.GERANT, null);
        inscritToken = login("inscrit@calma.tn");
        gerantToken = login("gerant@calma.tn");

        atlas = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(6).type(TypeSalle.SALLE_REUNION)
                .actif(true).build());
        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .heureOuverture(LocalTime.of(8, 0)).heureFermeture(LocalTime.of(20, 0))
                .dureeMaxMinutes(240).tempsBattementMinutes(15).build());
    }

    /** Les autres classes de test suppriment les utilisateurs sans passer par les réservations : on nettoie après soi. */
    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        regleRepository.deleteAll();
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

    private ResultActions reserver(String token, Long salleId, String debut, String fin, String type,
                                   Integer participants) throws Exception {
        String json = """
                {"salleId":%d,"date":"%s","heureDebut":"%s","heureFin":"%s","typeReservation":"%s","nombreParticipants":%s}
                """.formatted(salleId, jour, debut, fin, type, participants);
        var request = post(RESERVATIONS).contentType(MediaType.APPLICATION_JSON).content(json);
        return mockMvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private void reservationExistante(String debut, String fin, StatutReservation statut) {
        reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas)
                .dateDebut(jour.atTime(LocalTime.parse(debut))).dateFin(jour.atTime(LocalTime.parse(fin)))
                .typeReservation(TypeReservation.INDIVIDUELLE).nombreParticipants(1).statut(statut).build());
    }

    // ------------------------------------------------------------------ Test 1 : réservation individuelle

    @Test
    @DisplayName("Test 1 - réservation individuelle : 201, nombreParticipants forcé à 1, statuts par défaut")
    void individuelleCreee() throws Exception {
        reserver(inscritToken, atlas.getId(), "10:00", "12:00", "INDIVIDUELLE", 4)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message", containsString("Votre réservation est confirmée")))
                .andExpect(jsonPath("$.message", containsString("Salle Atlas")))
                .andExpect(jsonPath("$.reservation.id").isNumber())
                .andExpect(jsonPath("$.reservation.userId").value(inscrit.getId()))
                .andExpect(jsonPath("$.reservation.salleId").value(atlas.getId()))
                .andExpect(jsonPath("$.reservation.salleNom").value("Salle Atlas"))
                .andExpect(jsonPath("$.reservation.date").value(jour.toString()))
                .andExpect(jsonPath("$.reservation.heureDebut").value("10:00"))
                .andExpect(jsonPath("$.reservation.heureFin").value("12:00"))
                .andExpect(jsonPath("$.reservation.typeReservation").value("INDIVIDUELLE"))
                .andExpect(jsonPath("$.reservation.nombreParticipants").value(1))
                .andExpect(jsonPath("$.reservation.statut").value("CONFIRMEE"))
                .andExpect(jsonPath("$.reservation.statutPaiement").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.reservation.montantTotal").doesNotExist())
                .andExpect(jsonPath("$.reservation.createdAt").exists());

        tx.executeWithoutResult(s -> {
            Reservation saved = reservationRepository.findAll().getFirst();
            assertThat(saved.getUser().getId()).isEqualTo(inscrit.getId());
            assertThat(saved.getNombreParticipants()).isEqualTo(1);
            assertThat(saved.getStatutPaiement()).isEqualTo(StatutPaiement.EN_ATTENTE);
        });
    }

    // ------------------------------------------------------------------ Test 2 : réservation de groupe

    @Test
    @DisplayName("Test 2 - réservation de groupe valide (participants <= capacité) : 201")
    void groupeCree() throws Exception {
        reserver(inscritToken, atlas.getId(), "14:00", "16:00", "GROUPE", 6)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reservation.typeReservation").value("GROUPE"))
                .andExpect(jsonPath("$.reservation.nombreParticipants").value(6))
                .andExpect(jsonPath("$.message", containsString("en groupe, 6 participants")));
    }

    @Test
    @DisplayName("Test 2 - groupe : 400 si nombreParticipants manquant, < 2 ou > capacité ; rien en base")
    void groupeInvalide() throws Exception {
        reserver(inscritToken, atlas.getId(), "14:00", "16:00", "GROUPE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("nombreParticipants"))
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("obligatoire")));
        reserver(inscritToken, atlas.getId(), "14:00", "16:00", "GROUPE", 1)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("au moins 2")));
        reserver(inscritToken, atlas.getId(), "14:00", "16:00", "GROUPE", 7)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("nombreParticipants"))
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("dépasse la capacité")));
        assertThat(reservationRepository.count()).isZero();
    }

    // ------------------------------------------------------------------ Test 3 : chevauchement et battement

    @Test
    @DisplayName("Test 3 - 409 si le créneau chevauche une réservation existante")
    void chevauchementRefuse() throws Exception {
        reservationExistante("10:00", "12:00", StatutReservation.CONFIRMEE);

        reserver(inscritToken, atlas.getId(), "11:00", "13:00", "INDIVIDUELLE", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("n'est pas disponible")))
                .andExpect(jsonPath("$.message", containsString("10:00 à 12:00")));
        reserver(inscritToken, atlas.getId(), "09:00", "13:00", "INDIVIDUELLE", null) // englobe
                .andExpect(status().isConflict());
        assertThat(reservationRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Test 3 - 409 si le temps de battement n'est pas respecté (avant ou après), accepté à 15 min pile")
    void tempsBattement() throws Exception {
        reservationExistante("10:00", "12:00", StatutReservation.CONFIRMEE);

        reserver(inscritToken, atlas.getId(), "12:10", "13:00", "INDIVIDUELLE", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("temps de battement de 15 min")))
                .andExpect(jsonPath("$.message", containsString("12:15 au plus tôt")));
        reserver(inscritToken, atlas.getId(), "09:00", "09:50", "INDIVIDUELLE", null)
                .andExpect(status().isConflict());

        reserver(inscritToken, atlas.getId(), "12:15", "13:00", "INDIVIDUELLE", null).andExpect(status().isCreated());
        reserver(inscritToken, atlas.getId(), "08:00", "09:45", "INDIVIDUELLE", null).andExpect(status().isCreated());
        assertThat(reservationRepository.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("Une réservation annulée libère le créneau")
    void annuleeIgnoree() throws Exception {
        reservationExistante("10:00", "12:00", StatutReservation.ANNULEE);
        reserver(inscritToken, atlas.getId(), "10:00", "12:00", "INDIVIDUELLE", null).andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------ Autres contrôles

    @Test
    @DisplayName("400 : salle inexistante ou désactivée, créneau hors horaires ou trop long, champs manquants")
    void autresRejets() throws Exception {
        reserver(inscritToken, 999_999L, "10:00", "12:00", "INDIVIDUELLE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("salleId"));

        atlas.setActif(false);
        salleRepository.save(atlas);
        reserver(inscritToken, atlas.getId(), "10:00", "12:00", "INDIVIDUELLE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("n'est plus proposée")));
        atlas.setActif(true);
        salleRepository.save(atlas);

        reserver(inscritToken, atlas.getId(), "07:00", "09:00", "INDIVIDUELLE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("creneau"))
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("heure d'ouverture")));
        reserver(inscritToken, atlas.getId(), "08:00", "13:00", "INDIVIDUELLE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].message", containsString("durée maximale")));
        reserver(inscritToken, atlas.getId(), "12:00", "10:00", "INDIVIDUELLE", null)
                .andExpect(status().isBadRequest());

        mockMvc.perform(post(RESERVATIONS).header("Authorization", inscritToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", hasSize(5)));
        assertThat(reservationRepository.count()).isZero();
    }

    @Test
    @DisplayName("400 : date passée")
    void datePassee() throws Exception {
        String json = """
                {"salleId":%d,"date":"%s","heureDebut":"10:00","heureFin":"11:00","typeReservation":"INDIVIDUELLE"}
                """.formatted(atlas.getId(), LocalDate.now().minusDays(1));
        mockMvc.perform(post(RESERVATIONS).header("Authorization", inscritToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("date"));
    }

    @Test
    @DisplayName("401 sans token, 403 pour le gérant")
    void securite() throws Exception {
        reserver(null, atlas.getId(), "10:00", "12:00", "INDIVIDUELLE", null).andExpect(status().isUnauthorized());
        reserver(gerantToken, atlas.getId(), "10:00", "12:00", "INDIVIDUELLE", null).andExpect(status().isForbidden());
        assertThat(reservationRepository.count()).isZero();
    }

    @Test
    @DisplayName("GET /api/salles : catalogue des salles actives pour un inscrit")
    void catalogueSallesActives() throws Exception {
        salleRepository.save(Salle.builder().nom("Salle Fermée").capacite(4).type(TypeSalle.SALLE_REVISION)
                .actif(false).build());
        mockMvc.perform(get("/api/salles").header("Authorization", inscritToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].nom").value("Salle Atlas"));
    }
}
