package calmaworkBE.entities.enums;



public enum Role {
    INSCRIT,
    GERANT,
    AGENT_SUIVI,
    AGENT_PAIEMENT,
    PARENT;

    public boolean isAgent() {
        return this == AGENT_SUIVI || this == AGENT_PAIEMENT;
    }
}
