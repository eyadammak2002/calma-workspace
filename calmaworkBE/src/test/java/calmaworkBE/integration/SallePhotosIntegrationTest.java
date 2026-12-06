package calmaworkBE.integration;

import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.RoomPhotoRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.TypeSalle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SallePhotosIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationRepository notificationRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private calmaworkBE.dao.NotificationPreferenceRepository notificationPreferenceRepository;


    private static final String PASSWORD = "motdepasse123";
    private static final Path PHOTO_DIRECTORY = createPhotoDirectory();

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        registry.add("calma.storage.room-photos.directory", () -> PHOTO_DIRECTORY.toString());
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private SalleRepository salleRepository;
    @Autowired
    private ReservationRepository reservationRepository;
    @Autowired
    private RoomPhotoRepository roomPhotoRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper jsonMapper;

    private String gerantToken;
    private String inscritToken;
    private Salle salle;

    @BeforeEach
    void setUp() throws Exception {
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();
        roomPhotoRepository.deleteAll();
        salleRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        userRepository.deleteAll();
        try (var files = Files.list(PHOTO_DIRECTORY)) {
            files.forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ex) {
                    throw new IllegalStateException("Impossible de nettoyer le répertoire de test", ex);
                }
            });
        }

        createUser("gerant-photos@calma.tn", Role.GERANT, null);
        createUser("inscrit-photos@calma.tn", Role.INSCRIT, Profil.ETUDIANT);
        gerantToken = login("gerant-photos@calma.tn");
        inscritToken = login("inscrit-photos@calma.tn");
        salle = salleRepository.save(Salle.builder().nom("Salle Atlas").capacite(8).type(TypeSalle.SALLE_REUNION).build());
    }

    @Test
    void gerantReplacesOrderedPhotosAndPubliclyServesPersistedFiles() throws Exception {
        byte[] png = imageBytes("png");
        byte[] jpeg = imageBytes("jpg");
        MockMultipartFile selection = selection("""
                {"photos":[
                  {"photoId":null,"uploadIndex":0,"principale":false},
                  {"photoId":null,"uploadIndex":1,"principale":true}
                ]}
                """);

        String response = mockMvc.perform(multipart("/api/gerant/salles/{id}/photos", salle.getId())
                        .file(selection)
                        .file(new MockMultipartFile("files", "atlas.png", "image/png", png))
                        .file(new MockMultipartFile("files", "atlas.jpg", "image/jpeg", jpeg))
                        .header("Authorization", gerantToken)
                        .with(request -> {
                            request.setMethod("PUT");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.photos", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$.photos[0].nomFichier").value("atlas.png"))
                .andExpect(jsonPath("$.photos[0].principale").value(false))
                .andExpect(jsonPath("$.photos[1].nomFichier").value("atlas.jpg"))
                .andExpect(jsonPath("$.photos[1].principale").value(true))
                .andReturn().getResponse().getContentAsString();

        long principalId = jsonMapper.readTree(response).get("photos").get(1).get("id").asLong();
        String imageUrl = jsonMapper.readTree(response).get("photos").get(1).get("url").asString();
        mockMvc.perform(get(imageUrl))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(jpeg));

        mockMvc.perform(get("/api/public/salles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photos", org.hamcrest.Matchers.hasSize(2)));

        mockMvc.perform(multipart("/api/gerant/salles/{id}/photos", salle.getId())
                        .file(selection("""
                                {"photos":[{"photoId":%d,"uploadIndex":null,"principale":true}]}
                                """.formatted(principalId)))
                        .header("Authorization", gerantToken)
                        .with(request -> {
                            request.setMethod("PUT");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.photos", org.hamcrest.Matchers.hasSize(1)))
                .andExpect(jsonPath("$.photos[0].id").value(principalId));

        assertThat(storedFileCount()).isEqualTo(1);
    }

    @Test
    void invalidImageAndNonManagerUploadsAreRejected() throws Exception {
        MockMultipartFile invalidImage = new MockMultipartFile("files", "not-a-jpeg.jpg", "image/jpeg", imageBytes("png"));
        MockMultipartFile selection = selection("""
                {"photos":[{"photoId":null,"uploadIndex":0,"principale":true}]}
                """);

        mockMvc.perform(multipart("/api/gerant/salles/{id}/photos", salle.getId())
                        .file(selection)
                        .file(invalidImage)
                        .header("Authorization", gerantToken)
                        .with(request -> {
                            request.setMethod("PUT");
                            return request;
                        }))
                .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/gerant/salles/{id}/photos", salle.getId())
                        .file(selection)
                        .file(new MockMultipartFile("files", "salle.png", "image/png", imageBytes("png")))
                        .header("Authorization", inscritToken)
                        .with(request -> {
                            request.setMethod("PUT");
                            return request;
                        }))
                .andExpect(status().isForbidden());

        assertThat(storedFileCount()).isZero();
        assertThat(roomPhotoRepository.findBySalleIdOrderByOrdreAffichageAscIdAsc(salle.getId())).isEmpty();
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

    private static MockMultipartFile selection(String json) {
        return new MockMultipartFile("selection", "selection.json", MediaType.APPLICATION_JSON_VALUE,
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static byte[] imageBytes(String format) throws Exception {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0x336699);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }

    private static Path createPhotoDirectory() {
        try {
            return Files.createTempDirectory("calma-room-photos-test");
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private static long storedFileCount() throws Exception {
        try (var files = Files.list(PHOTO_DIRECTORY)) {
            return files.count();
        }
    }
}
