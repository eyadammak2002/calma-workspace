package calmaworkBE.integration;

import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US12 : GET /api/reservations/me (base H2, migrations réelles). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MesReservationsIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String ME = "/api/reservations/me";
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
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private final LocalDate aujourdhui = LocalDate.now();
    private User moi;
    private User autre;
    private Salle atlas;
    private Salle cedre;

    @BeforeEach
    void setUp() {
        nettoyer();
        moi = createUser("moi@calma.tn", Role.INSCRIT);
        autre = createUser("autre@calma.tn", Role.INSCRIT);
        createUser("gerant@calma.tn", Role.GERANT);
        atlas = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(8).type(TypeSalle.SALLE_REUNION).build());
        cedre = salleRepository.save(Salle.builder().nom("Box Cèdre").capacite(1).type(TypeSalle.SALLE_INDIVIDUELLE).build());
    }

    /** Les autres classes de test suppriment les utilisateurs sans passer par les réservations : on nettoie après soi. */
    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User createUser(String email, Role role) {
        return userRepository.save(User.builder().nom("Nom").prenom("Prenom").email(email)
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(role)
                .profil(role == Role.INSCRIT ? Profil.ETUDIANT : null).actif(true).build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"motDePasse\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + jsonMapper.readTree(body).get("token").asString();
    }

    private void reservation(User user, Salle salle, LocalDate jour, int heureDebut, int heureFin,
                             TypeReservation type, int participants, StatutReservation statut, StatutPaiement paiement) {
        reservationRepository.save(Reservation.builder().user(user).salle(salle)
                .dateDebut(jour.atTime(heureDebut, 0)).dateFin(jour.atTime(heureFin, 0))
                .typeReservation(type).nombreParticipants(participants).statut(statut).statutPaiement(paiement).build());
    }

    // ------------------------------------------------------------------ Test 1

    @Test
    @DisplayName("Test 1 - mes réservations à venir et passées, triées, avec la salle ; jamais celles des autres")
    void mesReservations() throws Exception {
        // À venir (insérées dans le désordre)
        reservation(moi, atlas, aujourdhui.plusDays(10), 14, 16, TypeReservation.GROUPE, 5, StatutReservation.CONFIRMEE, StatutPaiement.PAYE);
        reservation(moi, cedre, aujourdhui.plusDays(2), 9, 11, TypeReservation.INDIVIDUELLE, 1, StatutReservation.CONFIRMEE, StatutPaiement.EN_ATTENTE);
        // Passées : terminée (calculée), plus ancienne, et annulée dans le futur
        reservation(moi, atlas, aujourdhui.minusDays(3), 10, 12, TypeReservation.GROUPE, 3, StatutReservation.CONFIRMEE, StatutPaiement.PAYE);
        reservation(moi, cedre, aujourdhui.minusDays(30), 8, 9, TypeReservation.INDIVIDUELLE, 1, StatutReservation.TERMINEE, StatutPaiement.PAYE);
        reservation(moi, atlas, aujourdhui.plusDays(5), 10, 11, TypeReservation.INDIVIDUELLE, 1, StatutReservation.ANNULEE, StatutPaiement.EN_ATTENTE);
        // Réservations d'un autre inscrit : jamais renvoyées
        reservation(autre, atlas, aujourdhui.plusDays(1), 10, 12, TypeReservation.INDIVIDUELLE, 1, StatutReservation.CONFIRMEE, StatutPaiement.EN_ATTENTE);
        reservation(autre, atlas, aujourdhui.minusDays(1), 10, 12, TypeReservation.INDIVIDUELLE, 1, StatutReservation.CONFIRMEE, StatutPaiement.EN_ATTENTE);

        mockMvc.perform(get(ME).header("Authorization", login("moi@calma.tn")))
                .andExpect(status().isOk())
                // À venir : la plus proche d'abord
                .andExpect(jsonPath("$.aVenir", hasSize(2)))
                .andExpect(jsonPath("$.aVenir[*].date", contains(
                        aujourdhui.plusDays(2).toString(), aujourdhui.plusDays(10).toString())))
                .andExpect(jsonPath("$.aVenir[0].salleNom").value("Box Cèdre"))
                .andExpect(jsonPath("$.aVenir[0].salleType").value("SALLE_INDIVIDUELLE"))
                .andExpect(jsonPath("$.aVenir[0].salleTypeLibelle").value("Salle individuelle"))
                .andExpect(jsonPath("$.aVenir[0].heureDebut").value("09:00"))
                .andExpect(jsonPath("$.aVenir[0].heureFin").value("11:00"))
                .andExpect(jsonPath("$.aVenir[0].statutPaiement").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.aVenir[1].typeReservation").value("GROUPE"))
                .andExpect(jsonPath("$.aVenir[1].nombreParticipants").value(5))
                .andExpect(jsonPath("$.aVenir[1].statutPaiement").value("PAYE"))
                .andExpect(jsonPath("$.aVenir[*].statut", everyItem(is("CONFIRMEE"))))
                // Passées : la plus récente d'abord ; confirmée et finie -> TERMINEE ; annulée -> reste ANNULEE
                .andExpect(jsonPath("$.passees", hasSize(3)))
                .andExpect(jsonPath("$.passees[*].date", contains(aujourdhui.plusDays(5).toString(),
                        aujourdhui.minusDays(3).toString(), aujourdhui.minusDays(30).toString())))
                .andExpect(jsonPath("$.passees[*].statut", contains("ANNULEE", "TERMINEE", "TERMINEE")))
                .andExpect(jsonPath("$..userId", everyItem(is(moi.getId().intValue()))));
    }

    @Test
    @DisplayName("Aucune réservation : deux listes vides")
    void aucuneReservation() throws Exception {
        reservation(autre, atlas, aujourdhui.plusDays(1), 10, 12, TypeReservation.INDIVIDUELLE, 1, StatutReservation.CONFIRMEE, StatutPaiement.EN_ATTENTE);
        mockMvc.perform(get(ME).header("Authorization", login("moi@calma.tn")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aVenir", hasSize(0)))
                .andExpect(jsonPath("$.passees", hasSize(0)));
    }

    @Test
    @DisplayName("Réservation en cours (commencée, pas finie) : encore « à venir »")
    void reservationEnCours() throws Exception {
        LocalDateTime maintenant = LocalDateTime.now();
        reservationRepository.save(Reservation.builder().user(moi).salle(atlas)
                .dateDebut(maintenant.minusMinutes(30)).dateFin(maintenant.plusMinutes(30)).build());
        mockMvc.perform(get(ME).header("Authorization", login("moi@calma.tn")))
                .andExpect(jsonPath("$.aVenir", hasSize(1)))
                .andExpect(jsonPath("$.passees", hasSize(0)));
    }

    // ------------------------------------------------------------------ Test 2

    @Test
    @DisplayName("Test 2 - 401 sans token ou avec un token invalide ; 403 pour un gérant")
    void securite() throws Exception {
        mockMvc.perform(get(ME)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ME).header("Authorization", "Bearer faux.token.jwt")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ME).header("Authorization", login("gerant@calma.tn"))).andExpect(status().isForbidden());
    }
}
