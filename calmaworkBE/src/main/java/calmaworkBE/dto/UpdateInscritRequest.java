package calmaworkBE.dto;

import calmaworkBE.entities.enums.Profil;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Corps de PUT /api/gerant/inscrits/{id} : informations modifiables par le gérant (le mot de passe ne change pas ici). */
public record UpdateInscritRequest(
        @NotBlank(message = "Le nom est obligatoire")
        @Size(max = 100, message = "Le nom ne doit pas dépasser 100 caractères")
        String nom,

        @NotBlank(message = "Le prénom est obligatoire")
        @Size(max = 100, message = "Le prénom ne doit pas dépasser 100 caractères")
        String prenom,

        @NotBlank(message = "L'email est obligatoire")
        @Email(message = "L'email n'est pas valide")
        @Size(max = 150, message = "L'email ne doit pas dépasser 150 caractères")
        String email,

        @NotNull(message = "Le profil est obligatoire")
        Profil profil,

        @Email(message = "L'email du parent n'est pas valide")
        @Size(max = 150, message = "L'email du parent ne doit pas dépasser 150 caractères")
        String emailParent
) {
}
