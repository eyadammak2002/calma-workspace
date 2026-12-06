package calmaworkBE.service.impl;

import calmaworkBE.dao.UserRepository;
import calmaworkBE.dto.InscritResponse;
import calmaworkBE.dto.UpdateInscritRequest;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.exception.BusinessValidationException;
import calmaworkBE.exception.EmailAlreadyUsedException;
import calmaworkBE.exception.InscritHasHistoryException;
import calmaworkBE.exception.ResourceNotFoundException;
import calmaworkBE.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Gestion des inscrits (comptes INSCRIT) par le gérant : liste, modification, activation et suppression. */
@Service
@RequiredArgsConstructor
public class InscritAdminService {

    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<InscritResponse> lister(Profil profil) {
        return userRepository.findByRoleIn(List.of(Role.INSCRIT), Sort.by(Sort.Direction.DESC, "dateCreation", "id"))
                .stream()
                .filter(u -> profil == null || u.getProfil() == profil)
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public InscritResponse modifier(Long id, UpdateInscritRequest request) {
        User inscrit = trouver(id);
        String email = UserMapper.normalizeEmail(request.email());
        if (userRepository.existsByEmailAndIdNot(email, id)) {
            throw new EmailAlreadyUsedException(email);
        }
        String emailParent = request.emailParent() == null || request.emailParent().isBlank()
                ? null : UserMapper.normalizeEmail(request.emailParent());
        if (request.profil() == Profil.ELEVE_SECONDAIRE && emailParent == null && inscrit.getEmailParent() == null) {
            throw new BusinessValidationException("emailParent", "L'e-mail du parent est obligatoire pour un élève du secondaire");
        }
        inscrit.setNom(request.nom().trim());
        inscrit.setPrenom(request.prenom().trim());
        inscrit.setEmail(email);
        inscrit.setProfil(request.profil());
        if (emailParent != null || request.profil() != Profil.ELEVE_SECONDAIRE) {
            inscrit.setEmailParent(request.profil() == Profil.ELEVE_SECONDAIRE ? emailParent : null);
        }
        try {
            return toResponse(userRepository.saveAndFlush(inscrit));
        } catch (DataIntegrityViolationException ex) {
            throw new EmailAlreadyUsedException(email);
        }
    }

    @Transactional
    public InscritResponse setActif(Long id, boolean actif) {
        User inscrit = trouver(id);
        inscrit.setActif(actif);
        return toResponse(userRepository.save(inscrit));
    }

    /** Supprime l'inscrit s'il n'a aucun historique ; sinon 409 (le désactiver à la place). */
    @Transactional
    public void supprimer(Long id) {
        User inscrit = trouver(id);
        try {
            userRepository.delete(inscrit);
            userRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new InscritHasHistoryException(inscrit.getPrenom() + " " + inscrit.getNom());
        }
    }

    private User trouver(Long id) {
        return userRepository.findById(id)
                .filter(u -> u.getRole() == Role.INSCRIT)
                .orElseThrow(() -> new ResourceNotFoundException("Inscrit introuvable"));
    }

    private InscritResponse toResponse(User u) {
        return new InscritResponse(u.getId(), u.getNom(), u.getPrenom(), u.getEmail(), u.getProfil(),
                u.getEmailParent(), u.isActif(), u.getDateCreation());
    }
}
