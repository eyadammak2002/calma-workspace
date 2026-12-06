package calmaworkBE.dto;

import calmaworkBE.dto.CalculTarif.Mode;
import calmaworkBE.entities.enums.TypeReservation;
import calmaworkBE.entities.enums.TypeSalle;

import java.math.BigDecimal;

/**
 * Réponse de POST /api/reservations/preview (US15) : récapitulatif complet avant confirmation.
 * Aucune réservation n'est créée : le montant est calculé mais pas persisté.
 */
public record ReservationPreviewResponse(
        Long salleId,
        String salleNom,
        TypeSalle salleType,
        String salleTypeLibelle,
        String date,
        String heureDebut,
        String heureFin,
        long dureeMinutes,
        TypeReservation typeReservation,
        int nombreParticipants,
        BigDecimal tarifHoraire,
        BigDecimal tarifJournalier,
        BigDecimal montantHoraire,
        BigDecimal montantTotal,
        Mode modeRetenu,
        String devise,
        BigDecimal montantAvantReduction,
        BigDecimal montantReduction,
        BigDecimal heuresInclusesAppliquees,
        Long abonnementId,
        String abonnementNom,
        BigDecimal tauxReduction,
        /** Abonnement non appliqué : raison à afficher à l'inscrit (null si appliqué ou sans abonnement). */
        String abonnementMotifRefus
) {
}
