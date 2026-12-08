package calmaworkBE.dto;

import calmaworkBE.entities.enums.Profil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps de POST /api/auth/google.
 *
 * @param credential  jeton d'identité (JWT) délivré par Google Identity Services
 * @param profil      requis uniquement pour créer un nouveau compte (sinon 400 « profil »)
 * @param emailParent requis pour un nouveau compte « élève du secondaire »
 */
public record GoogleLoginRequest(
        @NotBlank(message = "Le jeton Google est obligatoire")
        @Size(max = 4096, message = "Le jeton Google est invalide")
        String credential,
        Profil profil,
        @Size(max = 150, message = "L'e-mail du parent ne doit pas dépasser 150 caractères")
        String emailParent
) {
}
