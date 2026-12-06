package calmaworkBE.dto;

import java.math.BigDecimal;

/** Chiffres clés de la page « Gestion des abonnements » de l'agent de paiement (mois en cours). */
public record AgentAbonnementStatsResponse(
        long paiementsEnAttente,
        long paiementsConfirmesMois,
        long abonnementsActifs,
        BigDecimal montantEncaisseMois
) {
}
