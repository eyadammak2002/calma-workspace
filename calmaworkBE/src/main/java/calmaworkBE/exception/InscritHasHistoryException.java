package calmaworkBE.exception;

/** 409. Suppression refusée : l'inscrit a un historique (réservations, abonnements...) ; le désactiver à la place. */
public class InscritHasHistoryException extends RuntimeException {

    public InscritHasHistoryException(String nomComplet) {
        super("Impossible de supprimer « %s » : des réservations, abonnements ou autres données y sont liés. Désactivez le compte à la place : il ne pourra plus se connecter mais son historique sera conservé."
                .formatted(nomComplet));
    }
}
