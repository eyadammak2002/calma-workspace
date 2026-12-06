package calmaworkBE.integration;

import calmaworkBE.dao.RegleReservationRepository;
import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.TarifRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.RegleReservation;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.Tarif;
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
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US08 : GET /api/salles/disponibilites (frise de la recherche de salles), base H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DisponibilitesIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String URL = "/api/salles/disponibilites";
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
    private TarifRepository tarifRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private final LocalDate jour = LocalDate.now().plusDays(4);
    private String inscritToken;

    @BeforeEach
    void setUp() throws Exception {
        nettoyer();
        User inscrit = userRepository.save(User.builder().nom("Nom").prenom("Prenom").email("inscrit@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.INSCRIT).profil(Profil.ETUDIANT).actif(true).build());
        userRepository.save(User.builder().nom("Nom").prenom("Prenom").email("gerant@calma.tn")
                .motDePasse(passwordEncoder.encode(PASSWORD)).role(Role.GERANT).actif(true).build());
        inscritToken = login("inscrit@calma.tn");

        Salle atlas = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(8).type(TypeSalle.SALLE_REUNION).build());
        salleRepository.save(Salle.builder().nom("Box Cèdre").capacite(2).type(TypeSalle.SALLE_INDIVIDUELLE).build());
        salleRepository.save(Salle.builder().nom("Salle fermée").capacite(4).type(TypeSalle.SALLE_REVISION).actif(false).build());

        regleRepository.save(RegleReservation.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .heureOuverture(LocalTime.of(9, 0)).heureFermeture(LocalTime.of(18, 0))
                .dureeMaxMinutes(240).tempsBattementMinutes(15).build());
        tarifRepository.save(Tarif.builder().typeSalle(TypeSalle.SALLE_REUNION)
                .tarifHoraire(new BigDecimal("10.000")).tarifJournalier(new BigDecimal("50.000")).build());

        reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas)
                .dateDebut(jour.atTime(10, 0)).dateFin(jour.atTime(11, 0)).build());
        reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas).statut(StatutReservation.ANNULEE)
                .dateDebut(jour.atTime(14, 0)).dateFin(jour.atTime(15, 0)).build());
        // Un autre jour : ignorée
        reservationRepository.save(Reservation.builder().user(inscrit).salle(atlas)
                .dateDebut(jour.plusDays(1).atTime(9, 0)).dateFin(jour.plusDays(1).atTime(17, 0)).build());
    }

    @AfterEach
    void nettoyer() {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        salleRepository.deleteAll();
        regleRepository.deleteAll();
        tarifRepository.deleteAll();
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

    @Test
    @DisplayName("Toutes les salles actives du jour : horaires, occupations, plages libres (battement retiré) et tarif")
    void disponibilites() throws Exception {
        mockMvc.perform(get(URL).param("date", jour.toString()).header("Authorization", inscritToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(jour.toString()))
                // Frise : de la plus tôt ouverture (08:00, valeur par défaut) à la plus tard fermeture (20:00)
                .andExpect(jsonPath("$.heureMin").value("08:00"))
                .andExpect(jsonPath("$.heureMax").value("20:00"))
                .andExpect(jsonPath("$.salles", hasSize(2))) // la salle désactivée est exclue
                .andExpect(jsonPath("$.salles[0].salle.nom").value("Box Cèdre"))
                .andExpect(jsonPath("$.salles[0].occupations", hasSize(0)))
                .andExpect(jsonPath("$.salles[0].tarif").doesNotExist())
                .andExpect(jsonPath("$.salles[1].salle.nom").value("Salle Atlas"))
                .andExpect(jsonPath("$.salles[1].regles.heureOuverture").value("09:00"))
                .andExpect(jsonPath("$.salles[1].regles.tempsBattementMinutes").value(15))
                // Seule la réservation confirmée du jour est occupée ; l'annulée et celle du lendemain sont ignorées
                .andExpect(jsonPath("$.salles[1].occupations", hasSize(1)))
                .andExpect(jsonPath("$.salles[1].occupations[0].heureDebut").value("10:00"))
                .andExpect(jsonPath("$.salles[1].occupations[0].heureFin").value("11:00"))
                .andExpect(jsonPath("$.salles[1].plagesLibres[0].heureDebut").value("09:00"))
                .andExpect(jsonPath("$.salles[1].plagesLibres[0].heureFin").value("09:45"))
                .andExpect(jsonPath("$.salles[1].plagesLibres[1].heureDebut").value("11:15"))
                .andExpect(jsonPath("$.salles[1].plagesLibres[1].heureFin").value("18:00"))
                .andExpect(jsonPath("$.salles[1].tarif.tarifHoraire").value(10.0))
                // Aucune donnée personnelle sur les réservants
                .andExpect(jsonPath("$..userId").isEmpty())
                .andExpect(jsonPath("$..email").isEmpty());
    }

    @Test
    @DisplayName("400 date passée ou invalide ; 401 sans token ; 403 pour le gérant")
    void erreurs() throws Exception {
        mockMvc.perform(get(URL).param("date", LocalDate.now().minusDays(1).toString()).header("Authorization", inscritToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("date", "2030-13-01").header("Authorization", inscritToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("date"));
        mockMvc.perform(get(URL).param("date", jour.toString())).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL).param("date", jour.toString()).header("Authorization", login("gerant@calma.tn")))
                .andExpect(status().isForbidden());
    }
}
