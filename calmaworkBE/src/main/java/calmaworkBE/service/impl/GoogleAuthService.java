package calmaworkBE.service.impl;

import calmaworkBE.dao.UserRepository;
import calmaworkBE.dto.GoogleLoginRequest;
import calmaworkBE.dto.LoginResponse;
import calmaworkBE.dto.RegisterRequest;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.exception.BusinessValidationException;
import calmaworkBE.exception.InvalidCredentialsException;
import calmaworkBE.mapper.UserMapper;
import calmaworkBE.security.JwtService;
import calmaworkBE.service.interfaces.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Connexion / inscription avec Google : le frontend envoie le jeton d'identité Google, vérifié ici auprès de Google
 * (audience = notre client ID, e-mail vérifié). Compte existant : connexion. Nouveau compte : le profil est
 * obligatoire (400 « profil » tant qu'il manque), puis création avec les règles de l'inscription classique.
 * Le rôle reste INSCRIT/PARENT : jamais de rôle interne via Google.
 */
@Service
public class GoogleAuthService {

    private static final String TOKENINFO_URL = "https://oauth2.googleapis.com/tokeninfo?id_token={token}";
    private static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final String clientId;
    private final UserRepository userRepository;
    private final UserService userService;
    private final UserMapper userMapper;
    private final JwtService jwtService;
    private final RestClient restClient = RestClient.create();

    public GoogleAuthService(@Value("${calma.google.client-id:}") String clientId, UserRepository userRepository,
                             UserService userService, UserMapper userMapper, JwtService jwtService) {
        this.clientId = clientId == null ? "" : clientId.trim();
        this.userRepository = userRepository;
        this.userService = userService;
        this.userMapper = userMapper;
        this.jwtService = jwtService;
    }

    /** Client ID public à destination du frontend ; vide si la connexion Google n'est pas configurée. */
    public String clientId() {
        return clientId;
    }

    public LoginResponse login(GoogleLoginRequest request) {
        if (clientId.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "La connexion Google n'est pas configurée");
        }
        Map<String, Object> claims = verifier(request.credential());
        String email = UserMapper.normalizeEmail(String.valueOf(claims.get("email")));

        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null) {
            user = creer(email, claims, request);
        }
        if (!user.isActif()) {
            throw new InvalidCredentialsException("Ce compte est désactivé");
        }
        if (user.getRole() != Role.INSCRIT && user.getRole() != Role.PARENT) {
            throw new InvalidCredentialsException("Ce compte doit se connecter avec son mot de passe");
        }
        JwtService.IssuedToken token = jwtService.generate(user);
        return new LoginResponse(token.value(), "Bearer", jwtService.expiresInSeconds(), userMapper.toSummary(user));
    }

    private User creer(String email, Map<String, Object> claims, GoogleLoginRequest request) {
        if (request.profil() == null) {
            throw new BusinessValidationException("profil", "Choisissez votre profil pour créer votre compte");
        }
        String prenom = texte(claims.get("given_name"), texte(claims.get("name"), "Utilisateur"));
        String nom = texte(claims.get("family_name"), prenom);
        // Mot de passe aléatoire : le compte Google n'a pas de mot de passe utilisable
        userService.register(new RegisterRequest(
                tronquer(nom), tronquer(prenom), email, UUID.randomUUID().toString(),
                request.profil(), request.emailParent(), null));
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new InvalidCredentialsException("Connexion Google impossible"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> verifier(String credential) {
        Map<String, Object> claims;
        try {
            claims = restClient.get().uri(TOKENINFO_URL, credential).retrieve().body(Map.class);
        } catch (Exception ex) {
            throw new InvalidCredentialsException("Connexion Google refusée");
        }
        if (claims == null
                || !clientId.equals(claims.get("aud"))
                || !ISSUERS.contains(String.valueOf(claims.get("iss")))
                || !"true".equalsIgnoreCase(String.valueOf(claims.get("email_verified")))
                || claims.get("email") == null) {
            throw new InvalidCredentialsException("Connexion Google refusée");
        }
        return claims;
    }

    private static String texte(Object value, String defaut) {
        String s = value == null ? "" : value.toString().trim();
        return s.isEmpty() ? defaut : s;
    }

    private static String tronquer(String s) {
        return s.length() > 100 ? s.substring(0, 100) : s;
    }
}
