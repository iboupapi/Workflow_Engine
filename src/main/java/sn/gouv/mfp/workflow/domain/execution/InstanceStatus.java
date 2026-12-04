package sn.gouv.mfp.workflow.domain.execution;

/** Cycle de vie d'un dossier en cours de circulation. */
public enum InstanceStatus {
    /** Dossier ordinaire en cours (initiation en ligne droite). */
    ACTIVE,
    COMPLETED,
    CANCELLED,
    /** Rejet administratif définitif (action REJET_DEFINITIF, recette 6.10) : distinct de l'annulation usager. */
    REJECTED_FINAL,
    /**
     * Projet enfant créé par l'effet {@code CREER_ENFANT} (Sprint 6) : stationné à la
     * première station de son circuit. Comme {@code ACTIVE}, il autorise les transitions.
     */
    EN_CIRCUIT,
    /** Dossier parent ayant émis un projet de lettre (action LETTRE) : en attente de délivrance. */
    LETTRE,
    /** Projet de lettre délivré (action finale, effets ASSIGN_NUMBER + GENERATE_DOCUMENT + CLOTURE_PARENT). */
    DELIVRE,
    /** Dossier parent clôturé après délivrance de son projet de lettre. */
    CLOTURE
}
