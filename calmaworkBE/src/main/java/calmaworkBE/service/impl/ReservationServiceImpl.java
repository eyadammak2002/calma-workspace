package calmaworkBE.service.impl;

import calmaworkBE.dao.ReservationRepository;
import calmaworkBE.dao.SalleRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.dto.ApiError.FieldError;
import calmaworkBE.dto.CalculTarif;
import calmaworkBE.dto.ConformiteReservation;
import calmaworkBE.dto.CreateReservationRequest;
import calmaworkBE.dto.GerantReservationResponse;
import calmaworkBE.dto.MesReservationsResponse;
import calmaworkBE.dto.ReservationCreatedResponse;
import calmaworkBE.dto.ReservationPreviewResponse;
import calmaworkBE.dto.ReservationResponse;
import calmaworkBE.dto.ValidationCreneauResponse;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.Salle;
import calmaworkBE.entities.User;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.StatutPaiement;
import calmaworkBE.entities.enums.StatutReservation;
import calmaworkBE.entities.enums.TypeReservation;
import calmaworkBE.service.impl.SubscriptionService.ReservationAvantage;
import calmaworkBE.exception.BusinessValidationException;
import calmaworkBE.exception.InvalidCredentialsException;
import calmaworkBE.exception.ReservationConflictException;
import calmaworkBE.exception.ResourceNotFoundException;
import calmaworkBE.service.interfaces.AutorisationParentaleService;
import calmaworkBE.service.interfaces.RegleReservationService;
import calmaworkBE.service.interfaces.ReservationService;
import calmaworkBE.service.interfaces.TarifService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ReservationServiceImpl implements ReservationService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    /** ISO strict : refuse 2026-02-30 au lieu de le ramener au 28. */
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_FR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ReservationRepository reservationRepository;
    private final SalleRepository salleRepository;
    private final UserRepository userRepository;
    private final RegleReservationService regleService;
    private final TarifService tarifService;
    private final AutorisationParentaleService autorisationService;
    private final Clock clock;
    private final CheckInQrTokenService qrTokenService;
    private final SubscriptionService subscriptionService;
    private final ReservationNotificationService reservationNotificationService;
    private final ParentLiaisonService parentLiaison;

    @org.springframework.beans.factory.annotation.Value("${calma.checkin.qr-token-expiration-hours:24}")
    private int qrTokenExpirationHours;

    @Override
    @Transactional
    public ReservationCreatedResponse creerReservation(String emailInscrit, CreateReservationRequest request) {
        User user = inscritConnecte(emailInscrit);
        // US2 : un élève du secondaire (mineur) ne peut jamais réserver sans demande d'autorisation parentale
        boolean mineur = Profil.ELEVE_SECONDAIRE.equals(user.getProfil());
        String emailParent = null;
        if (mineur) {
            // Liaison créée à l'inscription : plus de saisie à chaque réservation (repli pour les anciens comptes)
            boolean lie = user.getEmailParent() != null && !user.getEmailParent().isBlank();
            emailParent = lie ? user.getEmailParent() : request.emailParent();
            verifierEmailParent(emailParent, user);
            if (!lie) {
                user.setEmailParent(emailParent.trim().toLowerCase());
                parentLiaison.inviter(user, user.getEmailParent());
            }
        }
        // Verrou sur la salle jusqu'à la fin de la transaction : sérialise les réservations concurrentes
        CreneauVerifie creneau = verifierCreneau(request, true);

        TarificationReservation tarification = calculerTarification(user.getId(), creneau, null, true);

        // US2 : le créneau est retenu temporairement jusqu'à la décision du parent
        StatutReservation statutInitial = mineur
                ? StatutReservation.EN_ATTENTE_AUTORISATION
                : StatutReservation.CONFIRMEE;

        Reservation reservation = reservationRepository.save(Reservation.builder()
                .user(user)
                .salle(creneau.salle())
                .dateDebut(creneau.debut())
                .dateFin(creneau.fin())
                .typeReservation(request.typeReservation())
                .nombreParticipants(creneau.participants())
                .statut(statutInitial)
                .statutPaiement(StatutPaiement.EN_ATTENTE)
                .montantTotal(tarification.montantFinal())
                .montantAvantReduction(tarification.montantAvantReduction())
                .montantReduction(tarification.montantReduction())
                .heuresInclusesAppliquees(tarification.heuresInclusesAppliquees())
                .subscription(tarification.abonnementId() == null ? null
                        : subscriptionService.reference(tarification.abonnementId()))
                .build());

        if (mineur) {
            autorisationService.creerAutorisation(reservation, emailParent);
        }
        reservationNotificationService.reservationCreee(reservation);

        String message = mineur
                ? messageEnAttenteAutorisation(reservation)
                : messageConfirmation(reservation);
        return new ReservationCreatedResponse(message, toResponse(reservation));
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationPreviewResponse previewReservation(String emailInscrit, CreateReservationRequest request) {
        User user = inscritConnecte(emailInscrit);
        // Mêmes contrôles que la création, sans verrou ni persistance
        CreneauVerifie c = verifierCreneau(request, false);
        long dureeMinutes = java.time.Duration.between(c.debut(), c.fin()).toMinutes();
        CalculTarif calcul = tarifService.calculerMeilleurTarif(c.salle().getType(), dureeMinutes);
        TarificationReservation tarification = appliquerAvantage(user.getId(), c, calcul, null, false);
        return new ReservationPreviewResponse(
                c.salle().getId(),
                c.salle().getNom(),
                c.salle().getType(),
                c.salle().getType().getLibelle(),
                c.debut().toLocalDate().toString(),
                c.debut().format(HH_MM),
                c.fin().format(HH_MM),
                dureeMinutes,
                request.typeReservation(),
                c.participants(),
                calcul.tarifHoraire(),
                calcul.tarifJournalier(),
                calcul.montantHoraire(),
                tarification.montantFinal(),
                calcul.mode(),
                calcul.devise(),
                tarification.montantAvantReduction(),
                tarification.montantReduction(),
                tarification.heuresInclusesAppliquees(),
                tarification.abonnementId(),
                nomFormule(tarification.abonnementId()),
                tauxFormule(tarification.abonnementId()),
                tarification.motifRefus()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ValidationCreneauResponse validerCreneau(String emailInscrit, CreateReservationRequest request) {
        inscritConnecte(emailInscrit);
        CreneauVerifie c = verifierCreneau(request, false);
        return new ValidationCreneauResponse(true, "Créneau disponible : %s, le %s de %s à %s.".formatted(
                c.salle().getNom(), c.debut().format(DATE_FR), c.debut().format(HH_MM), c.fin().format(HH_MM)),
                c.participants());
    }

    /**
     * Contrôles communs à la pré-validation (US13) et à la création (US09) : salle active, participants et capacité,
     * créneau futur, règles du type de salle, disponibilité avec temps de battement.
     *
     * @param verrou true à la création : verrou exclusif sur la salle (pas de double réservation simultanée)
     */
    private CreneauVerifie verifierCreneau(CreateReservationRequest request, boolean verrou) {
        LocalDate date = parseDate(request.date());
        LocalTime heureDebut = LocalTime.parse(request.heureDebut(), HH_MM); // format garanti par @Pattern
        LocalTime heureFin = LocalTime.parse(request.heureFin(), HH_MM);

        Salle salle = (verrou ? salleRepository.findByIdForUpdate(request.salleId()) : salleRepository.findById(request.salleId()))
                .orElseThrow(() -> new BusinessValidationException("salleId", "Cette salle n'existe pas"));
        if (!salle.isActif()) {
            throw new BusinessValidationException("salleId", "Cette salle n'est plus proposée à la réservation");
        }

        int participants = nombreParticipants(request.typeReservation(), request.nombreParticipants(), salle);

        LocalDateTime debut = date.atTime(heureDebut);
        LocalDateTime fin = date.atTime(heureFin);
        if (!debut.isAfter(maintenant())) {
            throw new BusinessValidationException("date", "Impossible de réserver un créneau déjà commencé ou passé");
        }

        ConformiteReservation conformite = regleService.verifierConformiteRegles(salle.getType(), heureDebut, heureFin);
        if (!conformite.conforme()) {
            throw new BusinessValidationException(conformite.violations().stream()
                    .map(v -> new FieldError("creneau", v))
                    .toList());
        }

        verifierDisponibilite(salle, debut, fin);
        return new CreneauVerifie(salle, debut, fin, participants);
    }

    private record CreneauVerifie(Salle salle, LocalDateTime debut, LocalDateTime fin, int participants) {
    }

    private TarificationReservation calculerTarification(Long userId, CreneauVerifie creneau,
                                                          Long reservationIgnoree, boolean verrouillerAbonnement) {
        ReservationAvantage avantage = verrouillerAbonnement
                ? subscriptionService.calculerAvantagePourReservation(userId, creneau.salle().getType(),
                        creneau.debut(), creneau.fin(), reservationIgnoree)
                : subscriptionService.calculerAvantage(userId, creneau.salle().getType(),
                        creneau.debut(), creneau.fin(), reservationIgnoree);
        long dureeMinutes = java.time.Duration.between(creneau.debut(), creneau.fin()).toMinutes();
        try {
            CalculTarif calcul = tarifService.calculerMeilleurTarif(creneau.salle().getType(), dureeMinutes);
            return calculerMontantAvecAvantage(calcul, avantage);
        } catch (BusinessValidationException e) {
            return new TarificationReservation(null, null, BigDecimal.ZERO,
                    avantage.includedHours(), avantage.subscriptionId(), avantage.motifRefus());
        }
    }

    private TarificationReservation appliquerAvantage(Long userId, CreneauVerifie creneau, CalculTarif calcul,
                                                       Long reservationIgnoree, boolean verrouillerAbonnement) {
        ReservationAvantage avantage = verrouillerAbonnement
                ? subscriptionService.calculerAvantagePourReservation(userId, creneau.salle().getType(),
                        creneau.debut(), creneau.fin(), reservationIgnoree)
                : subscriptionService.calculerAvantage(userId, creneau.salle().getType(),
                        creneau.debut(), creneau.fin(), reservationIgnoree);
        return calculerMontantAvecAvantage(calcul, avantage);
    }

    private TarificationReservation calculerMontantAvecAvantage(CalculTarif calcul, ReservationAvantage avantage) {
        BigDecimal avant = calcul.montant();
        BigDecimal heuresIncluses = avantage.eligible() ? avantage.includedHours() : BigDecimal.ZERO;
        BigDecimal creditInclus = calcul.tarifHoraire().multiply(heuresIncluses)
                .setScale(3, RoundingMode.HALF_UP).min(avant);
        BigDecimal apresCredit = avant.subtract(creditInclus);
        BigDecimal remisePourcentage = apresCredit.multiply(avantage.discountPercentage())
                .divide(BigDecimal.valueOf(100), 3, RoundingMode.HALF_UP);
        BigDecimal reduction = creditInclus.add(remisePourcentage).min(avant);
        return new TarificationReservation(avant.subtract(reduction), avant, reduction, heuresIncluses,
                avantage.eligible() ? avantage.subscriptionId() : null, avantage.motifRefus());
    }

    private record TarificationReservation(BigDecimal montantFinal,
                                           BigDecimal montantAvantReduction,
                                           BigDecimal montantReduction,
                                           BigDecimal heuresInclusesAppliquees,
                                           Long abonnementId,
                                           String motifRefus) {
    }

    @Override
    @Transactional(readOnly = true)
    public MesReservationsResponse mesReservations(String emailInscrit) {
        User user = inscritConnecte(emailInscrit);
        LocalDateTime maintenant = maintenant();

        List<ReservationResponse> aVenir = new ArrayList<>();
        List<ReservationResponse> passees = new ArrayList<>();
        // Triées par début croissant : « à venir » garde cet ordre, « passées » est inversée
        for (Reservation r : reservationRepository.findByUserIdWithSalle(user.getId())) {
            boolean terminee = !r.getDateFin().isAfter(maintenant);
            boolean active   = r.getStatut() == StatutReservation.CONFIRMEE
                             || r.getStatut() == StatutReservation.EN_ATTENTE_AUTORISATION;
            if (!terminee && active) {
                aVenir.add(toResponse(r));
            } else {
                StatutReservation statut = terminee && r.getStatut() == StatutReservation.CONFIRMEE
                        ? StatutReservation.TERMINEE : r.getStatut();
                passees.add(toResponse(r, statut));
            }
        }
        return new MesReservationsResponse(aVenir, passees.reversed());
    }

    // -------------------------------------------------------------------------
    // US1 — Annulation et modification
    // -------------------------------------------------------------------------

    @Override
    @Transactional
    public ReservationResponse annuler(String emailInscrit, Long reservationId) {
        User user = inscritConnecte(emailInscrit);
        Reservation r = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Réservation introuvable : " + reservationId));

        if (!r.getUser().getId().equals(user.getId())) {
            throw new ResourceNotFoundException("Réservation introuvable : " + reservationId);
        }
        if (r.getStatut() == StatutReservation.ANNULEE) {
            throw new BusinessValidationException("statut", "Cette réservation est déjà annulée");
        }
        if (!r.getDateFin().isAfter(maintenant())) {
            throw new BusinessValidationException("statut", "Impossible d'annuler une réservation passée");
        }

        if (r.getStatut() == StatutReservation.EN_ATTENTE_AUTORISATION) {
            autorisationService.cloreSiEnAttente(r);
        }
        r.setStatut(StatutReservation.ANNULEE);
        Reservation saved = reservationRepository.save(r);
        reservationNotificationService.reservationAnnulee(saved);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationPreviewResponse previewModification(String emailInscrit, Long reservationId,
                                                          CreateReservationRequest request) {
        User user = inscritConnecte(emailInscrit);
        Reservation existante = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Réservation introuvable : " + reservationId));
        if (!existante.getUser().getId().equals(user.getId())) {
            throw new ResourceNotFoundException("Réservation introuvable : " + reservationId);
        }

        CreneauVerifie c = verifierCreneauPourModification(request, existante.getId());
        long dureeMinutes = java.time.Duration.between(c.debut(), c.fin()).toMinutes();
        CalculTarif calcul = tarifService.calculerMeilleurTarif(c.salle().getType(), dureeMinutes);
        TarificationReservation tarification = appliquerAvantage(user.getId(), c, calcul, existante.getId(), false);
        return new ReservationPreviewResponse(
                c.salle().getId(), c.salle().getNom(),
                c.salle().getType(), c.salle().getType().getLibelle(),
                c.debut().toLocalDate().toString(),
                c.debut().format(HH_MM), c.fin().format(HH_MM),
                dureeMinutes, request.typeReservation(), c.participants(),
                calcul.tarifHoraire(), calcul.tarifJournalier(),
                calcul.montantHoraire(), tarification.montantFinal(),
                calcul.mode(), calcul.devise(), tarification.montantAvantReduction(),
                tarification.montantReduction(), tarification.heuresInclusesAppliquees(),
                tarification.abonnementId(),
                nomFormule(tarification.abonnementId()),
                tauxFormule(tarification.abonnementId()),
                tarification.motifRefus());
    }

    private String nomFormule(Long abonnementId) {
        var sub = abonnementId == null ? null : subscriptionService.reference(abonnementId);
        return sub == null ? null : sub.getPlanName();
    }

    private BigDecimal tauxFormule(Long abonnementId) {
        var sub = abonnementId == null ? null : subscriptionService.reference(abonnementId);
        return sub == null ? null : sub.getDiscountPercentage();
    }

    @Override
    @Transactional
    public ReservationResponse modifier(String emailInscrit, Long reservationId,
                                        CreateReservationRequest request) {
        User user = inscritConnecte(emailInscrit);
        Reservation r = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Réservation introuvable : " + reservationId));
        if (!r.getUser().getId().equals(user.getId())) {
            throw new ResourceNotFoundException("Réservation introuvable : " + reservationId);
        }
        if (r.getStatut() == StatutReservation.ANNULEE) {
            throw new BusinessValidationException("statut", "Impossible de modifier une réservation annulée");
        }
        if (!r.getDateFin().isAfter(maintenant())) {
            throw new BusinessValidationException("statut", "Impossible de modifier une réservation passée");
        }
        // US2 : l'accord parental porte sur un créneau précis ; un mineur annule puis refait une demande
        if (r.getStatut() == StatutReservation.EN_ATTENTE_AUTORISATION
                || Profil.ELEVE_SECONDAIRE.equals(user.getProfil())) {
            throw new BusinessValidationException("statut",
                    "Une réservation soumise à autorisation parentale ne peut pas être modifiée : "
                            + "annulez-la puis faites une nouvelle demande.");
        }

        CreneauVerifie c = verifierCreneauPourModification(request, r.getId());
        TarificationReservation tarification = calculerTarification(user.getId(), c, r.getId(), true);
        r.setSalle(c.salle());
        r.setDateDebut(c.debut());
        r.setDateFin(c.fin());
        r.setTypeReservation(request.typeReservation());
        r.setNombreParticipants(c.participants());
        r.setMontantTotal(tarification.montantFinal());
        r.setMontantAvantReduction(tarification.montantAvantReduction());
        r.setMontantReduction(tarification.montantReduction());
        r.setHeuresInclusesAppliquees(tarification.heuresInclusesAppliquees());
        r.setSubscription(tarification.abonnementId() == null ? null
                : subscriptionService.reference(tarification.abonnementId()));
        Reservation saved = reservationRepository.save(r);
        reservationNotificationService.reservationModifiee(saved);
        return toResponse(saved);
    }

    /** Mêmes contrôles que verifierCreneau, mais exclut la réservation courante du conflit. */
    private CreneauVerifie verifierCreneauPourModification(CreateReservationRequest request, Long excludeId) {
        LocalDate date = parseDate(request.date());
        LocalTime heureDebut = LocalTime.parse(request.heureDebut(), HH_MM);
        LocalTime heureFin   = LocalTime.parse(request.heureFin(), HH_MM);

        Salle salle = salleRepository.findById(request.salleId())
                .orElseThrow(() -> new BusinessValidationException("salleId", "Cette salle n'existe pas"));
        if (!salle.isActif()) {
            throw new BusinessValidationException("salleId", "Cette salle n'est plus proposée à la réservation");
        }

        int participants = nombreParticipants(request.typeReservation(), request.nombreParticipants(), salle);
        LocalDateTime debut = date.atTime(heureDebut);
        LocalDateTime fin   = date.atTime(heureFin);
        if (!debut.isAfter(maintenant())) {
            throw new BusinessValidationException("date", "Impossible de réserver un créneau déjà commencé ou passé");
        }

        ConformiteReservation conformite = regleService.verifierConformiteRegles(salle.getType(), heureDebut, heureFin);
        if (!conformite.conforme()) {
            throw new BusinessValidationException(conformite.violations().stream()
                    .map(v -> new FieldError("creneau", v)).toList());
        }

        int battement = regleService.getRegle(salle.getType()).tempsBattementMinutes();
        List<Reservation> conflits = reservationRepository.findChevauchementsSansReservation(
                salle.getId(), debut.minusMinutes(battement), fin.plusMinutes(battement),
                StatutReservation.ANNULEE, excludeId);
        if (!conflits.isEmpty()) {
            Reservation existante = conflits.get(0);
            String occupee = "la salle « %s » est déjà réservée de %s à %s le %s".formatted(salle.getNom(),
                    existante.getDateDebut().format(HH_MM), existante.getDateFin().format(HH_MM),
                    existante.getDateDebut().format(DATE_FR));
            boolean chevauchementDirect = existante.getDateDebut().isBefore(fin) && existante.getDateFin().isAfter(debut);
            if (chevauchementDirect) {
                throw new ReservationConflictException("Ce créneau n'est pas disponible : " + occupee + ".");
            }
            throw new ReservationConflictException(("Ce créneau ne respecte pas le temps de battement de %s : %s. "
                    + "Votre réservation doit commencer à %s au plus tôt ou se terminer à %s au plus tard.")
                    .formatted(RegleReservationServiceImpl.formatDuree(battement), occupee,
                            existante.getDateFin().plusMinutes(battement).format(HH_MM),
                            existante.getDateDebut().minusMinutes(battement).format(HH_MM)));
        }

        return new CreneauVerifie(salle, debut, fin, participants);
    }

    // -------------------------------------------------------------------------

    private User inscritConnecte(String email) {
        User user = userRepository.findByEmail(email)
                .filter(User::isActif)
                .orElseThrow(() -> new InvalidCredentialsException("Authentification requise"));
        if (user.getRole() != Role.INSCRIT) { // garde-fou : déjà filtré par SecurityConfig et @PreAuthorize
            throw new AccessDeniedException("Seul un inscrit peut réserver une salle");
        }
        return user;
    }

    private LocalDateTime maintenant() {
        return LocalDateTime.now(clock.withZone(ZoneId.systemDefault()));
    }

    /** Individuelle : toujours 1 (valeur envoyée ignorée). Groupe : obligatoire, >= 2 et <= capacité. */
    static int nombreParticipants(TypeReservation type, Integer demande, Salle salle) {
        if (type == TypeReservation.INDIVIDUELLE) {
            return 1;
        }
        if (demande == null) {
            throw new BusinessValidationException("nombreParticipants",
                    "Le nombre de participants est obligatoire pour une réservation de groupe");
        }
        if (demande < 2) {
            throw new BusinessValidationException("nombreParticipants",
                    "Une réservation de groupe compte au moins 2 participants");
        }
        if (demande > salle.getCapacite()) {
            throw new BusinessValidationException("nombreParticipants",
                    "Le nombre de participants (%d) dépasse la capacité de la salle « %s » (%d places)"
                            .formatted(demande, salle.getNom(), salle.getCapacite()));
        }
        return demande;
    }

    /**
     * Anti-chevauchement : aucune réservation non annulée de la salle ne doit couvrir
     * [debut - battement, fin + battement[. Un écart exactement égal au battement est accepté.
     */
    private void verifierDisponibilite(Salle salle, LocalDateTime debut, LocalDateTime fin) {
        int battement = regleService.getRegle(salle.getType()).tempsBattementMinutes();
        List<Reservation> conflits = reservationRepository.findChevauchements(salle.getId(),
                debut.minusMinutes(battement), fin.plusMinutes(battement), StatutReservation.ANNULEE);
        if (conflits.isEmpty()) {
            return;
        }
        Reservation existante = conflits.get(0);
        String occupee = "la salle « %s » est déjà réservée de %s à %s le %s".formatted(salle.getNom(),
                existante.getDateDebut().format(HH_MM), existante.getDateFin().format(HH_MM),
                existante.getDateDebut().format(DATE_FR));
        boolean chevauchementDirect = existante.getDateDebut().isBefore(fin) && existante.getDateFin().isAfter(debut);
        if (chevauchementDirect) {
            throw new ReservationConflictException("Ce créneau n'est pas disponible : " + occupee + ".");
        }
        throw new ReservationConflictException(("Ce créneau ne respecte pas le temps de battement de %s : %s. "
                + "Votre réservation doit commencer à %s au plus tôt ou se terminer à %s au plus tard.")
                .formatted(RegleReservationServiceImpl.formatDuree(battement), occupee,
                        existante.getDateFin().plusMinutes(battement).format(HH_MM),
                        existante.getDateDebut().minusMinutes(battement).format(HH_MM)));
    }

    private static LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value, ISO_DATE);
        } catch (DateTimeParseException e) {
            throw new BusinessValidationException("date", "La date n'est pas une date valide");
        }
    }

    private static String messageConfirmation(Reservation r) {
        String type = r.getTypeReservation() == TypeReservation.GROUPE
                ? "en groupe, %d participants".formatted(r.getNombreParticipants())
                : "individuelle";
        return "Votre réservation est confirmée : %s, le %s de %s à %s (%s).".formatted(r.getSalle().getNom(),
                r.getDateDebut().format(DATE_FR), r.getDateDebut().format(HH_MM), r.getDateFin().format(HH_MM), type);
    }

    private static String messageEnAttenteAutorisation(Reservation r) {
        return ("Votre demande de réservation est en attente d'autorisation parentale : %s, le %s de %s à %s. "
                + "Un e-mail a été envoyé à votre parent ou tuteur légal. Le créneau est retenu jusqu'à sa réponse.")
                .formatted(r.getSalle().getNom(), r.getDateDebut().format(DATE_FR),
                        r.getDateDebut().format(HH_MM), r.getDateFin().format(HH_MM));
    }

    private static final java.util.regex.Pattern EMAIL =
            java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    /** US2 : e-mail du parent obligatoire, valide et distinct de celui de l'élève. */
    private static void verifierEmailParent(String emailParent, User eleve) {
        if (emailParent == null || emailParent.isBlank()) {
            throw new BusinessValidationException("emailParent",
                    "L'e-mail de votre parent ou tuteur légal est obligatoire pour réserver.");
        }
        String email = emailParent.trim();
        if (email.length() > 150 || !EMAIL.matcher(email).matches()) {
            throw new BusinessValidationException("emailParent", "L'e-mail du parent n'est pas valide.");
        }
        if (email.equalsIgnoreCase(eleve.getEmail())) {
            throw new BusinessValidationException("emailParent",
                    "L'e-mail du parent doit être différent de votre propre adresse.");
        }
    }

    /** Gérant : toutes les réservations, les plus récentes d'abord, avec les informations de l'inscrit. */
    @Transactional(readOnly = true)
    public List<GerantReservationResponse> listPourGerant() {
        return reservationRepository.findAllForGerant().stream()
                .map(ReservationServiceImpl::toGerantResponse)
                .toList();
    }

    private static GerantReservationResponse toGerantResponse(Reservation r) {
        Salle salle = r.getSalle();
        String inscritNom = r.getUser() != null ? r.getUser().getPrenom() + " " + r.getUser().getNom() : "—";
        String inscritEmail = r.getUser() != null ? r.getUser().getEmail() : "—";
        return new GerantReservationResponse(
                r.getId(),
                r.getUser() == null ? null : r.getUser().getId(),
                inscritNom,
                inscritEmail,
                salle.getId(),
                salle.getNom(),
                salle.getType(),
                salle.getType().getLibelle(),
                r.getDateDebut().toLocalDate().toString(),
                r.getDateDebut().format(HH_MM),
                r.getDateFin().format(HH_MM),
                r.getTypeReservation(),
                r.getNombreParticipants(),
                r.getStatut(),
                r.getStatutPaiement(),
                r.getMontantTotal(),
                r.getDateCreation());
    }

    private ReservationResponse toResponse(Reservation r) {
        return toResponse(r, r.getStatut());
    }

    /** {@code statut} : statut à exposer (TERMINEE calculé pour une réservation confirmée déjà finie). */
    private ReservationResponse toResponse(Reservation r, StatutReservation statut) {
        Salle salle = r.getSalle();
        String qrCodeToken = r.getStatut() == StatutReservation.CONFIRMEE
                && qrTokenService != null
                && LocalDateTime.now(clock.withZone(ZoneId.systemDefault()))
                    .isBefore(r.getDateFin().plusHours(qrTokenExpirationHours).plusSeconds(1))
                ? qrTokenService.tokenFor(r, qrTokenExpirationHours)
                : null;
        return new ReservationResponse(
                r.getId(),
                r.getUser() == null ? null : r.getUser().getId(),
                salle.getId(),
                salle.getNom(),
                salle.getType(),
                salle.getType().getLibelle(),
                r.getDateDebut().toLocalDate().toString(),
                r.getDateDebut().format(HH_MM),
                r.getDateFin().format(HH_MM),
                r.getTypeReservation(),
                r.getNombreParticipants(),
                statut,
                r.getStatutPaiement(),
                r.getMontantTotal(),
                r.getDateCreation(),
                qrCodeToken,
                r.getMontantAvantReduction(),
                r.getMontantReduction(),
                r.getHeuresInclusesAppliquees(),
                r.getSubscription() == null ? null : r.getSubscription().getId());
    }
}
