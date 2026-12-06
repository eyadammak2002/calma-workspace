package calmaworkBE.integration;

import calmaworkBE.dao.EquipementRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Equipement;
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

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US05 : modification, activation / désactivation et suppression contrôlée d'une salle (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SalleManagementIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String SALLES = "/api/gerant/salles";
    private static final String PASSWORD = "motdepasse123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private SalleRepository salleRepository;
    @Autowired
    private EquipementRepository equipementRepository;
    @Autowired
    private ReservationRepository reservationRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private String gerantToken;
    private String suiviToken;
    private String inscritToken;
    private Salle atlas;
    private Equipement projecteur;
    private Equipement wifi;

    @BeforeEach
    void setUp() throws Exception {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        createUser("gerant@calma.tn", Role.GERANT, null);
        createUser("suivi@calma.tn", Role.AGENT_SUIVI, null);
        createUser("inscrit@calma.tn", Role.INSCRIT, Profil.ETUDIANT);
        gerantToken = login("gerant@calma.tn");
        suiviToken = login("suivi@calma.tn");
        inscritToken = login("inscrit@calma.tn");

        // Catalogue initial inséré par la migration V4
        projecteur = equipementRepository.findByNomIgnoreCase("Projecteur").orElseThrow();
        wifi = equipementRepository.findByNomIgnoreCase("Wi-Fi").orElseThrow();
        atlas = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(12).type(TypeSalle.SALLE_REUNION)
                .equipements(new HashSet<>(Set.of(projecteur))).build());
        salleRepository.save(Salle.builder().nom("Salle Brume").capacite(4).type(TypeSalle.SALLE_INDIVIDUELLE).build());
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

    private String salleJson(String nom, Object capacite, String type, String equipementIds, String nouveaux) {
        return """
                {"nom":%s,"capacite":%s,"type":%s,"equipementIds":%s,"nouveauxEquipements":%s}
                """.formatted(nom == null ? "null" : "\"" + nom + "\"", capacite,
                type == null ? "null" : "\"" + type + "\"", equipementIds, nouveaux);
    }

    private void addReservation(Salle salle, LocalDateTime debut) {
        reservationRepository.save(Reservation.builder().salle(salle).dateDebut(debut).dateFin(debut.plusHours(2)).build());
    }

    // ------------------------------------------------------------------ Test 1 : modification

    @Test
    @DisplayName("Test 1 - le gérant modifie nom, capacité, type et équipements : 200, persisté")
    void gerantUpdatesSalle() throws Exception {
        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salleJson("Salle Orion", 20, "SALLE_FORMATION_GROUPE", "[" + wifi.getId() + "]", "[\"Paperboard\"]")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(atlas.getId()))
                .andExpect(jsonPath("$.nom").value("Salle Orion"))
                .andExpect(jsonPath("$.capacite").value(20))
                .andExpect(jsonPath("$.type").value("SALLE_FORMATION_GROUPE"))
                .andExpect(jsonPath("$.typeLibelle").value("Salle de formation de groupe"))
                .andExpect(jsonPath("$.equipements[*].nom", containsInAnyOrder("Wi-Fi", "Paperboard")))
                .andExpect(jsonPath("$.actif").value(true));

        Salle saved = salleRepository.findWithEquipementsById(atlas.getId()).orElseThrow();
        assertThat(saved.getNom()).isEqualTo("Salle Orion");
        assertThat(saved.getCapacite()).isEqualTo(20);
        assertThat(saved.getEquipements()).extracting(Equipement::getNom).containsExactlyInAnyOrder("Wi-Fi", "Paperboard");
    }

    @Test
    @DisplayName("Modification : garder son propre nom est permis, prendre celui d'une autre salle donne 409")
    void updateNameConflict() throws Exception {
        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson("salle atlas", 14, "SALLE_REUNION", "[]", "[]")))
                .andExpect(status().isOk());

        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson("SALLE BRUME", 14, "SALLE_REUNION", "[]", "[]")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("nom"));
    }

    @Test
    @DisplayName("Modification invalide : 400 (champs obligatoires, capacité <= 0, type inconnu, équipement inexistant)")
    void updateValidation() throws Exception {
        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson(null, null, null, "[]", "[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("nom", "capacite", "type")));

        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson("Salle Atlas", 0, "SALLE_REUNION", "[]", "[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("capacite"));

        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson("Salle Atlas", 5, "AMPHI", "[]", "[]")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson("Salle Atlas", 5, "SALLE_REUNION", "[99999]", "[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("equipementIds"));

        assertThat(salleRepository.findById(atlas.getId()).orElseThrow().getCapacite()).isEqualTo(12);
    }

    @Test
    @DisplayName("Salle introuvable : 404 sur PUT, PATCH et DELETE")
    void unknownSalleReturns404() throws Exception {
        mockMvc.perform(put(SALLES + "/99999").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(salleJson("X", 2, "SALLE_REUNION", "[]", "[]")))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch(SALLES + "/99999/status").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete(SALLES + "/99999").header("Authorization", gerantToken))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ Test 2 : désactivation

    @Test
    @DisplayName("Test 2 - désactivation : actif = false, la salle reste en base et dans la liste ; réactivation possible")
    void gerantDeactivatesSalle() throws Exception {
        mockMvc.perform(patch(SALLES + "/" + atlas.getId() + "/status").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actif").value(false));

        assertThat(salleRepository.findById(atlas.getId()).orElseThrow().isActif()).isFalse();
        mockMvc.perform(get(SALLES).header("Authorization", gerantToken))
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(patch(SALLES + "/" + atlas.getId() + "/status").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":true}"))
                .andExpect(jsonPath("$.actif").value(true));

        mockMvc.perform(patch(SALLES + "/" + atlas.getId() + "/status").header("Authorization", gerantToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ Test 3 : suppression contrôlée

    @Test
    @DisplayName("Test 3a - suppression d'une salle sans réservation : 204, plus en base, équipements du catalogue conservés")
    void gerantDeletesSalleWithoutReservations() throws Exception {
        mockMvc.perform(delete(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken))
                .andExpect(status().isNoContent());

        assertThat(salleRepository.findById(atlas.getId())).isEmpty();
        assertThat(equipementRepository.findById(projecteur.getId())).isPresent();
    }

    @Test
    @DisplayName("Test 3b - suppression refusée (409) si une réservation est liée ; message suggérant la désactivation")
    void deleteRefusedWhenReservationsExist() throws Exception {
        addReservation(atlas, LocalDateTime.now().plusDays(3));

        mockMvc.perform(delete(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message", containsString("1 réservation(s)")))
                .andExpect(jsonPath("$.message", containsString("Désactivez-la")));

        assertThat(salleRepository.findById(atlas.getId())).isPresent();
    }

    @Test
    @DisplayName("Une réservation passée bloque aussi la suppression (historique conservé)")
    void pastReservationAlsoBlocksDeletion() throws Exception {
        addReservation(atlas, LocalDateTime.now().minusMonths(2));

        mockMvc.perform(delete(SALLES + "/" + atlas.getId()).header("Authorization", gerantToken))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ 401 / 403

    @Test
    @DisplayName("Autres rôles : 403 sur modification, statut et suppression ; sans token : 401")
    void nonGerantForbidden() throws Exception {
        String body = salleJson("Piratee", 2, "SALLE_REUNION", "[]", "[]");
        for (String token : new String[]{suiviToken, inscritToken}) {
            mockMvc.perform(put(SALLES + "/" + atlas.getId()).header("Authorization", token)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
            mockMvc.perform(patch(SALLES + "/" + atlas.getId() + "/status").header("Authorization", token)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"actif\":false}")).andExpect(status().isForbidden());
            mockMvc.perform(delete(SALLES + "/" + atlas.getId()).header("Authorization", token))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(delete(SALLES + "/" + atlas.getId())).andExpect(status().isUnauthorized());

        Salle unchanged = salleRepository.findById(atlas.getId()).orElseThrow();
        assertThat(unchanged.getNom()).isEqualTo("Salle Atlas");
        assertThat(unchanged.isActif()).isTrue();
    }
}
