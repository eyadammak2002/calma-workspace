package calmaworkBE.dto;

import calmaworkBE.entities.enums.Profil;

import java.time.LocalDateTime;

/** Un inscrit (client de l'espace) tel que le gérant le consulte : aucun champ lié au mot de passe. */
public record InscritResponse(
        Long id,
        String nom,
        String prenom,
        String email,
        Profil profil,
        String emailParent,
        boolean actif,
        LocalDateTime dateCreation
) {
}
