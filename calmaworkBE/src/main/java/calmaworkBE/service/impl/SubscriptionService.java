package calmaworkBE.service.impl;

import calmaworkBE.dao.SubscriptionPaymentRepository;
import calmaworkBE.dao.SubscriptionPlanRepository;
import calmaworkBE.dao.UserRepository;
import calmaworkBE.dao.UserSubscriptionRepository;
import calmaworkBE.dto.SubscriptionManagerStatsResponse;
import calmaworkBE.dto.SubscriptionPaymentResponse;
import calmaworkBE.dto.SubscriptionPlanRequest;
import calmaworkBE.dto.SubscriptionPlanResponse;
import calmaworkBE.dto.UserSubscriptionResponse;
import calmaworkBE.entities.SubscriptionPayment;
import calmaworkBE.entities.SubscriptionPlan;
import calmaworkBE.entities.User;
import calmaworkBE.entities.UserSubscription;
import calmaworkBE.entities.enums.ModePaiement;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.entities.enums.StatutAbonnement;
import calmaworkBE.entities.enums.StatutPaiementAbonnement;
import calmaworkBE.entities.enums.TypeSalle;
import calmaworkBE.exception.BusinessValidationException;
import calmaworkBE.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SubscriptionService {
    private static final Set<StatutAbonnement> BLOQUANTS = EnumSet.of(
            StatutAbonnement.EN_ATTENTE_PAIEMENT,
            StatutAbonnement.ACTIF,
            StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT,
            StatutAbonnement.SUSPENDU
    );
    private static final Set<StatutAbonnement> AVEC_AVANTAGES = EnumSet.of(
            StatutAbonnement.ACTIF,
            StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT,
            StatutAbonnement.PAIEMENT_ECHOUE
    );

    private final SubscriptionPlanRepository planRepository;
    private final UserSubscriptionRepository subscriptionRepository;
    private final SubscriptionPaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<SubscriptionPlanResponse> offres() {
        return planRepository.findByActiveTrueOrderByMonthlyPriceAsc().stream().map(this::planResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<SubscriptionPlanResponse> plansManager() {
        return planRepository.findAllByOrderByCreatedAtDesc().stream().map(this::planResponse).toList();
    }

    @Transactional
    public SubscriptionPlanResponse creerPlan(SubscriptionPlanRequest request) {
        String normalizedName = request.name().trim();
        if (planRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new BusinessValidationException("name", "Une formule porte déjà ce nom.");
        }
        SubscriptionPlan plan = new SubscriptionPlan();
        appliquer(plan, request);
        return planResponse(planRepository.save(plan));
    }

    @Transactional
    public SubscriptionPlanResponse modifierPlan(Long id, SubscriptionPlanRequest request) {
        SubscriptionPlan plan = planRepository.findById(id)
                .orElseThrow(() -> new BusinessValidationException("planId", "Formule introuvable."));
        if (planRepository.existsByNameIgnoreCaseAndIdNot(request.name().trim(), id)) {
            throw new BusinessValidationException("name", "Une formule porte déjà ce nom.");
        }
        appliquer(plan, request);
        return planResponse(planRepository.save(plan));
    }

    @Transactional
    public void supprimerPlan(Long id) {
        SubscriptionPlan plan = planRepository.findById(id)
                .orElseThrow(() -> new BusinessValidationException("planId", "Formule introuvable."));
        if (subscriptionRepository.existsByPlanIdAndStatusIn(id, EnumSet.of(
                StatutAbonnement.ACTIF, StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT,
                StatutAbonnement.SUSPENDU, StatutAbonnement.EN_ATTENTE_PAIEMENT))) {
            throw new BusinessValidationException("planId", "Cette formule est utilisée par un abonnement actif ou en attente.");
        }
        // Archive rather than delete to preserve references and subscription history.
        plan.setActive(false);
        planRepository.save(plan);
    }

    @Transactional(readOnly = true)
    public SubscriptionManagerStatsResponse statistiques(LocalDate dateDebut, LocalDate dateFin,
                                                          Long planId, StatutAbonnement status) {
        LocalDate today = LocalDate.now(clock);
        LocalDate startDate = dateDebut == null ? today.withDayOfMonth(1) : dateDebut;
        LocalDate endDate = dateFin == null ? today : dateFin;
        if (endDate.isBefore(startDate)) {
            throw new BusinessValidationException("dateFin", "La fin de période doit être égale ou postérieure au début.");
        }
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.plusDays(1).atStartOfDay();
        List<UserSubscription> all = subscriptionRepository.findAllForManager().stream()
                .filter(subscription -> planId == null || subscription.getPlan().getId().equals(planId))
                .filter(subscription -> status == null || subscription.getStatus() == status)
                .toList();
        List<SubscriptionManagerStatsResponse.PopularPlan> popular = all.stream()
                .collect(java.util.stream.Collectors.groupingBy(s -> s.getPlan().getId(),
                        java.util.stream.Collectors.counting()))
                .entrySet().stream()
                .map(entry -> {
                    SubscriptionPlan plan = all.stream().filter(s -> s.getPlan().getId().equals(entry.getKey()))
                            .findFirst().orElseThrow().getPlan();
                    return new SubscriptionManagerStatsResponse.PopularPlan(entry.getKey(), plan.getName(), entry.getValue());
                })
                .sorted((a, b) -> Long.compare(b.subscribers(), a.subscribers()))
                .limit(5).toList();
        return new SubscriptionManagerStatsResponse(
                all.stream().map(subscription -> subscription.getUser().getId()).distinct().count(),
                count(all, StatutAbonnement.ACTIF) + count(all, StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT),
                count(all, StatutAbonnement.EXPIRE),
                count(all, StatutAbonnement.ANNULE),
                paymentRepository.countFailuresBetween(start, end, planId),
                paymentRepository.revenueBetween(start, end, planId),
                popular);
    }

    @Transactional
    public UserSubscriptionResponse demanderSouscription(String email, Long planId) {
        User user = utilisateurVerrouille(email);
        if (subscriptionRepository.existsByUserIdAndStatusIn(user.getId(), BLOQUANTS)) {
            throw new BusinessValidationException("subscription", "Vous avez déjà un abonnement actif ou en attente.");
        }
        SubscriptionPlan plan = planRepository.findById(planId)
                .filter(SubscriptionPlan::isActive)
                .orElseThrow(() -> new BusinessValidationException("planId", "Cette formule n'est pas disponible."));
        UserSubscription subscription = new UserSubscription();
        subscription.setUser(user);
        subscription.setPlan(plan);
        subscription.setPlanName(plan.getName());
        subscription.setMonthlyPrice(plan.getMonthlyPrice());
        subscription.setCurrency(plan.getCurrency());
        subscription.setIncludedHours(plan.getIncludedHours());
        subscription.setDiscountPercentage(plan.getDiscountPercentage());
        subscription.setAllowedRoomTypes(plan.getAllowedRoomTypes());
        subscription.setMaxReservations(plan.getMaxReservations());
        subscription.setTerms(plan.getTerms());
        subscription.setStatus(StatutAbonnement.EN_ATTENTE_PAIEMENT);
        subscription = subscriptionRepository.saveAndFlush(subscription);
        creerPaiement(subscription, user);
        return subscriptionResponse(subscription);
    }

    @Transactional(readOnly = true)
    public List<UserSubscriptionResponse> abonnementsUtilisateur(String email) {
        User user = utilisateur(email);
        List<SubscriptionPayment> payments = paymentRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        return subscriptionRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(subscription -> subscriptionResponse(subscription, payments)).toList();
    }

    @Transactional(readOnly = true)
    public List<UserSubscriptionResponse> abonnementsManager() {
        List<SubscriptionPayment> payments = paymentRepository.findAll();
        return subscriptionRepository.findAllForManager().stream()
                .map(subscription -> subscriptionResponse(subscription, payments)).toList();
    }

    @Transactional
    public UserSubscriptionResponse annuler(String email, Long id) {
        User user = utilisateur(email);
        UserSubscription subscription = subscriptionRepository.findByIdForUpdate(id)
                .filter(item -> item.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Abonnement introuvable."));
        if (subscription.getStatus() == StatutAbonnement.EN_ATTENTE_PAIEMENT) {
            subscription.setStatus(StatutAbonnement.ANNULE);
            annulerPaiementsEnAttente(subscription);
        } else if (subscription.getStatus() == StatutAbonnement.ACTIF
                || subscription.getStatus() == StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT) {
            subscription.setCancelAtPeriodEnd(true);
            subscription.setStatus(StatutAbonnement.ACTIF);
            annulerPaiementsEnAttente(subscription);
        } else {
            throw new BusinessValidationException("subscriptionId", "Cet abonnement ne peut plus être annulé.");
        }
        emailService.notifierAnnulation(subscription);
        return subscriptionResponse(subscriptionRepository.save(subscription));
    }

    @Transactional
    public UserSubscriptionResponse demanderRenouvellement(String email, Long id) {
        User user = utilisateur(email);
        UserSubscription subscription = subscriptionRepository.findByIdForUpdate(id)
                .filter(item -> item.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Abonnement introuvable."));
        LocalDateTime now = LocalDateTime.now(clock);
        if (!Set.of(StatutAbonnement.ACTIF, StatutAbonnement.PAIEMENT_ECHOUE,
                StatutAbonnement.EXPIRE, StatutAbonnement.ANNULE).contains(subscription.getStatus())) {
            throw new BusinessValidationException("subscriptionId", "Un paiement est déjà en attente pour cet abonnement.");
        }
        if (subscription.getStatus() == StatutAbonnement.ACTIF && !subscription.isCancelAtPeriodEnd()
                && subscription.getCurrentPeriodEnd().isAfter(now.plusDays(7))) {
            throw new BusinessValidationException("subscriptionId", "Le renouvellement sera disponible dans les 7 jours précédant l'échéance.");
        }
        if (paymentRepository.existsBySubscriptionIdAndStatus(subscription.getId(), StatutPaiementAbonnement.EN_ATTENTE)) {
            throw new BusinessValidationException("subscriptionId", "Un règlement est déjà en attente.");
        }
        subscription.setCancelAtPeriodEnd(false);
        subscription.setStatus(subscription.getCurrentPeriodEnd() != null
                && subscription.getCurrentPeriodEnd().isAfter(now)
                ? StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT : StatutAbonnement.EN_ATTENTE_PAIEMENT);
        subscription = subscriptionRepository.saveAndFlush(subscription);
        creerPaiement(subscription, user);
        return subscriptionResponse(subscription);
    }

    @Transactional(readOnly = true)
    public List<SubscriptionPaymentResponse> paiementsAConfirmer() {
        return paymentRepository.findByStatusWithDetails(StatutPaiementAbonnement.EN_ATTENTE).stream()
                .map(this::paymentResponse).toList();
    }

    /** Paiements déjà traités (confirmés ou en échec), les plus récents d'abord. */
    @Transactional(readOnly = true)
    public List<SubscriptionPaymentResponse> historiquePaiements() {
        return paymentRepository.findByStatusInWithDetails(
                        List.of(StatutPaiementAbonnement.PAYE, StatutPaiementAbonnement.ECHEC)).stream()
                .map(this::paymentResponse).toList();
    }

    @Transactional(readOnly = true)
    public calmaworkBE.dto.AgentAbonnementStatsResponse statistiquesAgent() {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime start = today.withDayOfMonth(1).atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();
        long actifs = subscriptionRepository.findAllForManager().stream()
                .filter(s -> s.getStatus() == StatutAbonnement.ACTIF
                        || s.getStatus() == StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT)
                .count();
        return new calmaworkBE.dto.AgentAbonnementStatsResponse(
                paymentRepository.countByStatus(StatutPaiementAbonnement.EN_ATTENTE),
                paymentRepository.countPaidBetween(start, end),
                actifs,
                paymentRepository.revenueBetween(start, end, null));
    }

    @Transactional
    public SubscriptionPaymentResponse confirmerPaiement(String emailAgent, Long paymentId, ModePaiement method) {
        SubscriptionPayment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new BusinessValidationException("paymentId", "Paiement d'abonnement introuvable."));
        if (payment.getStatus() != StatutPaiementAbonnement.EN_ATTENTE) {
            throw new BusinessValidationException("paymentId", "Ce paiement a déjà été traité.");
        }
        if (method != ModePaiement.ESPECES && method != ModePaiement.CARTE) {
            throw new BusinessValidationException("method", "Choisissez un paiement en espèces ou par carte.");
        }
        User agent = userRepository.findByEmail(emailAgent)
                .filter(User::isActif)
                .filter(user -> user.getRole() == Role.AGENT_PAIEMENT)
                .orElseThrow(() -> new BusinessValidationException("agent", "Accès réservé à un agent de paiement actif."));
        LocalDateTime now = LocalDateTime.now(clock);
        UserSubscription subscription = payment.getSubscription();
        LocalDateTime periodStart = subscription.getCurrentPeriodEnd() != null
                && subscription.getCurrentPeriodEnd().isAfter(now)
                ? subscription.getCurrentPeriodEnd() : now;
        LocalDateTime periodEnd = periodStart.plusMonths(1);
        payment.setAgent(agent);
        payment.setMethod(method);
        payment.setPaymentDate(now);
        payment.setPeriodStart(periodStart);
        payment.setPeriodEnd(periodEnd);
        payment.setStatus(StatutPaiementAbonnement.PAYE);
        subscription.setStatus(StatutAbonnement.ACTIF);
        subscription.setStartDate(subscription.getStartDate() == null ? now : subscription.getStartDate());
        subscription.setCurrentPeriodStart(periodStart);
        subscription.setCurrentPeriodEnd(periodEnd);
        subscription.setCancelAtPeriodEnd(false);
        subscription.setLastReminderSentAt(null);
        String year = String.valueOf(now.getYear());
        paymentRepository.saveAndFlush(payment);
        payment.setReference("ABO-" + year + "-" + String.format(Locale.ROOT, "%06d", payment.getId()));
        emailService.notifierPaiementAbonnement(subscription, true);
        return paymentResponse(paymentRepository.save(payment));
    }

    @Transactional
    public SubscriptionPaymentResponse marquerEchec(String emailAgent, Long paymentId) {
        SubscriptionPayment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new BusinessValidationException("paymentId", "Paiement d'abonnement introuvable."));
        if (payment.getStatus() != StatutPaiementAbonnement.EN_ATTENTE) {
            throw new BusinessValidationException("paymentId", "Ce paiement a déjà été traité.");
        }
        User agent = userRepository.findByEmail(emailAgent)
                .filter(User::isActif)
                .filter(user -> user.getRole() == Role.AGENT_PAIEMENT)
                .orElseThrow(() -> new BusinessValidationException("agent", "Accès réservé à un agent de paiement actif."));
        payment.setStatus(StatutPaiementAbonnement.ECHEC);
        payment.setAgent(agent);
        payment.setPaymentDate(LocalDateTime.now(clock));
        UserSubscription subscription = payment.getSubscription();
        subscription.setStatus(StatutAbonnement.PAIEMENT_ECHOUE);
        emailService.notifierPaiementAbonnement(subscription, false);
        return paymentResponse(paymentRepository.save(payment));
    }

    private void annulerPaiementsEnAttente(UserSubscription subscription) {
        paymentRepository.findBySubscriptionIdAndStatus(subscription.getId(), StatutPaiementAbonnement.EN_ATTENTE)
                .forEach(payment -> {
                    payment.setStatus(StatutPaiementAbonnement.ANNULE);
                    paymentRepository.save(payment);
                });
    }

    @Transactional
    public void traiterEcheances() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (UserSubscription subscription : subscriptionRepository.findByStatusInAndCurrentPeriodEndLessThanEqual(
                List.of(StatutAbonnement.ACTIF, StatutAbonnement.EN_ATTENTE_RENOUVELLEMENT,
                        StatutAbonnement.PAIEMENT_ECHOUE), now)) {
            subscription.setStatus(subscription.isCancelAtPeriodEnd()
                    ? StatutAbonnement.ANNULE : StatutAbonnement.EXPIRE);
            subscriptionRepository.save(subscription);
        }
        LocalDateTime reminderStart = now.plusDays(3).toLocalDate().atStartOfDay();
        LocalDateTime reminderEnd = reminderStart.plusDays(1);
        for (UserSubscription subscription : subscriptionRepository.findByStatusAndCurrentPeriodEndBetweenAndLastReminderSentAtIsNull(
                StatutAbonnement.ACTIF, reminderStart, reminderEnd)) {
            if (!subscription.isCancelAtPeriodEnd()) {
                emailService.notifierRappelRenouvellement(subscription);
                subscription.setLastReminderSentAt(now);
                subscriptionRepository.save(subscription);
            }
        }
    }

    @Transactional(readOnly = true)
    public SubscriptionPayment getReceiptPayment(String email, Long paymentId) {
        User user = utilisateur(email);
        SubscriptionPayment payment = paymentRepository.findByIdWithReceiptDetails(paymentId)
                .filter(item -> item.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Reçu introuvable."));
        if (payment.getStatus() != StatutPaiementAbonnement.PAYE) {
            throw new BusinessValidationException("paymentId", "Le reçu est disponible uniquement après confirmation du paiement.");
        }
        return payment;
    }

    @Transactional(readOnly = true)
    public ReservationAvantage calculerAvantage(Long userId, TypeSalle typeSalle, LocalDateTime debut,
                                                LocalDateTime fin, Long reservationIgnoree) {
        if (userId == null) return ReservationAvantage.sansAbonnement();
        UserSubscription subscription = subscriptionRepository
                .findTopByUserIdAndStatusInOrderByCreatedAtDesc(userId, AVEC_AVANTAGES).orElse(null);
        return calculerAvantage(subscription, userId, typeSalle, debut, fin, reservationIgnoree);
    }

    @Transactional
    public ReservationAvantage calculerAvantagePourReservation(Long userId, TypeSalle typeSalle,
                                                                 LocalDateTime debut, LocalDateTime fin,
                                                                 Long reservationIgnoree) {
        if (userId == null) return ReservationAvantage.sansAbonnement();
        UserSubscription candidate = subscriptionRepository
                .findTopByUserIdAndStatusInOrderByCreatedAtDesc(userId, AVEC_AVANTAGES).orElse(null);
        if (candidate == null) return ReservationAvantage.sansAbonnement();
        UserSubscription subscription = subscriptionRepository.findByIdForUpdate(candidate.getId())
                .filter(item -> item.getUser().getId().equals(userId)).orElse(null);
        return calculerAvantage(subscription, userId, typeSalle, debut, fin, reservationIgnoree);
    }

    @Transactional(readOnly = true)
    public UserSubscription reference(Long id) {
        return subscriptionRepository.getReferenceById(id);
    }

    private ReservationAvantage calculerAvantage(UserSubscription subscription, Long userId, TypeSalle typeSalle,
                                                  LocalDateTime debut, LocalDateTime fin, Long reservationIgnoree) {
        if (subscription == null) return ReservationAvantage.sansAbonnement();
        if (!periodeValide(subscription, debut, fin)) {
            LocalDateTime finPeriode = subscription.getCurrentPeriodEnd();
            return ReservationAvantage.refuse("Ce créneau est en dehors de la période de validité de votre abonnement"
                    + (finPeriode == null ? "." : " (jusqu'au "
                    + finPeriode.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ")."));
        }
        Set<TypeSalle> types = allowedTypes(subscription.getAllowedRoomTypes());
        if (!types.contains(typeSalle)) {
            return ReservationAvantage.refuse("Le type de salle « " + typeSalle.getLibelle() + " » n'est pas couvert par votre formule « "
                    + subscription.getPlanName() + " » (salles couvertes : "
                    + types.stream().map(TypeSalle::getLibelle).collect(java.util.stream.Collectors.joining(", ")) + ").");
        }
        if (subscription.getMaxReservations() != null) {
            long reservations = subscriptionRepository.countReservations(
                    subscription.getId(), subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(),
                    reservationIgnoree);
            if (reservations >= subscription.getMaxReservations()) {
                return ReservationAvantage.refuse("Votre formule « " + subscription.getPlanName()
                        + " » a atteint son nombre maximal de réservations (" + subscription.getMaxReservations()
                        + ") pour cette période.");
            }
        }
        long dureeMinutes = java.time.Duration.between(debut, fin).toMinutes();
        BigDecimal heuresInclusesAppliquees = BigDecimal.ZERO;
        if (subscription.getIncludedHours() != null && subscription.getIncludedHours().signum() > 0) {
            long minutesUtilisees = subscriptionRepository.sumUsedMinutes(
                    subscription.getId(), subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(),
                    reservationIgnoree);
            long minutesIncluses = subscription.getIncludedHours().multiply(BigDecimal.valueOf(60))
                    .setScale(0, RoundingMode.FLOOR).longValue();
            long minutesCredit = Math.max(0, Math.min(dureeMinutes, minutesIncluses - minutesUtilisees));
            heuresInclusesAppliquees = BigDecimal.valueOf(minutesCredit).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
        }
        return new ReservationAvantage(subscription.getId(), heuresInclusesAppliquees,
                subscription.getDiscountPercentage(), true);
    }

    private boolean periodeValide(UserSubscription sub, LocalDateTime debut, LocalDateTime fin) {
        LocalDateTime now = LocalDateTime.now(clock);
        return sub.getCurrentPeriodStart() != null && sub.getCurrentPeriodEnd() != null
                && !now.isBefore(sub.getCurrentPeriodStart()) && now.isBefore(sub.getCurrentPeriodEnd())
                && !debut.isBefore(sub.getCurrentPeriodStart()) && debut.isBefore(sub.getCurrentPeriodEnd())
                && !fin.isAfter(sub.getCurrentPeriodEnd());
    }

    private void creerPaiement(UserSubscription subscription, User user) {
        SubscriptionPayment payment = new SubscriptionPayment();
        payment.setSubscription(subscription);
        payment.setUser(user);
        payment.setAmount(subscription.getMonthlyPrice());
        payment.setCurrency(subscription.getCurrency());
        payment.setReference("PENDING-" + java.util.UUID.randomUUID());
        payment.setStatus(StatutPaiementAbonnement.EN_ATTENTE);
        paymentRepository.save(payment);
    }

    private User utilisateurVerrouille(String email) {
        User user = utilisateur(email);
        return userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new BusinessValidationException("user", "Compte introuvable."));
    }

    private User utilisateur(String email) {
        return userRepository.findByEmail(email)
                .filter(user -> user.getRole() == Role.INSCRIT && user.isActif())
                .orElseThrow(() -> new BusinessValidationException("user", "Accès réservé aux inscrits actifs."));
    }

    private void appliquer(SubscriptionPlan plan, SubscriptionPlanRequest request) {
        String currency = request.currency().trim().toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) throw new BusinessValidationException("currency", "Devise invalide.");
        if (request.allowedRoomTypes().stream().distinct().count() != request.allowedRoomTypes().size()) {
            throw new BusinessValidationException("allowedRoomTypes", "Les types de salles ne doivent pas être dupliqués.");
        }
        plan.setName(request.name().trim());
        plan.setDescription(request.description().trim());
        plan.setMonthlyPrice(request.monthlyPrice().setScale(3, RoundingMode.HALF_UP));
        plan.setCurrency(currency);
        plan.setIncludedHours(request.includedHours());
        plan.setDiscountPercentage(request.discountPercentage());
        plan.setAllowedRoomTypes(String.join(",", request.allowedRoomTypes().stream().map(Enum::name).toList()));
        plan.setMaxReservations(request.maxReservations());
        plan.setTerms(request.terms().trim());
        plan.setActive(request.active());
    }

    private SubscriptionPlanResponse planResponse(SubscriptionPlan plan) {
        return new SubscriptionPlanResponse(plan.getId(), plan.getName(), plan.getDescription(),
                plan.getMonthlyPrice(), plan.getCurrency(), plan.getIncludedHours(), plan.getDiscountPercentage(),
                allowedTypes(plan.getAllowedRoomTypes()).stream().toList(), plan.getMaxReservations(), plan.getTerms(),
                plan.isActive(), subscriptionRepository.countByPlanId(plan.getId()), plan.getCreatedAt(), plan.getUpdatedAt());
    }

    private UserSubscriptionResponse subscriptionResponse(UserSubscription subscription) {
        return subscriptionResponse(subscription, paymentRepository.findByUserIdOrderByCreatedAtDesc(
                subscription.getUser().getId()));
    }

    private UserSubscriptionResponse subscriptionResponse(UserSubscription subscription, List<SubscriptionPayment> payments) {
        List<SubscriptionPaymentResponse> history = payments.stream()
                .filter(payment -> payment.getSubscription().getId().equals(subscription.getId()))
                .map(this::paymentResponse).toList();
        BigDecimal usedHours = BigDecimal.ZERO;
        if (subscription.getCurrentPeriodStart() != null && subscription.getCurrentPeriodEnd() != null) {
            Long minutes = subscriptionRepository.sumUsedMinutes(subscription.getId(),
                    subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(), null);
            usedHours = BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
        }
        return new UserSubscriptionResponse(subscription.getId(), subscription.getPlan().getId(),
                subscription.getPlanName(), subscription.getMonthlyPrice(), subscription.getCurrency(),
                subscription.getIncludedHours(), subscription.getDiscountPercentage(),
                subscription.getAllowedRoomTypes(), subscription.getMaxReservations(), subscription.getTerms(),
                subscription.getStatus(), subscription.getStartDate(), subscription.getCurrentPeriodStart(),
                subscription.getCurrentPeriodEnd(), subscription.isCancelAtPeriodEnd(), usedHours, history);
    }

    private SubscriptionPaymentResponse paymentResponse(SubscriptionPayment payment) {
        User user = payment.getUser();
        return new SubscriptionPaymentResponse(payment.getId(), payment.getSubscription().getId(),
                payment.getSubscription().getPlanName(), payment.getAmount(), payment.getCurrency(),
                payment.getReference(), payment.getStatus(), payment.getMethod(), payment.getPaymentDate(),
                payment.getCreatedAt(), user.getPrenom() + " " + user.getNom(), user.getEmail());
    }

    private static Set<TypeSalle> allowedTypes(String names) {
        if (names == null || names.isBlank()) return Set.of();
        return Arrays.stream(names.split(",")).map(String::trim).map(TypeSalle::valueOf)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static long count(List<UserSubscription> subscriptions, StatutAbonnement status) {
        return subscriptions.stream().filter(subscription -> subscription.getStatus() == status).count();
    }

    public record ReservationAvantage(Long subscriptionId, BigDecimal includedHours,
                                      BigDecimal discountPercentage, boolean eligible, String motifRefus) {
        public ReservationAvantage(Long subscriptionId, BigDecimal includedHours,
                                   BigDecimal discountPercentage, boolean eligible) {
            this(subscriptionId, includedHours, discountPercentage, eligible, null);
        }

        static ReservationAvantage sansAbonnement() {
            return new ReservationAvantage(null, BigDecimal.ZERO, BigDecimal.ZERO, false, null);
        }

        /** Abonnement présent mais non applicable : le motif est montré à l'inscrit. */
        static ReservationAvantage refuse(String motif) {
            return new ReservationAvantage(null, BigDecimal.ZERO, BigDecimal.ZERO, false, motif);
        }
    }
}
