package sn.gouv.mfp.workflow.domain.definition;

/** Périmètre d'application d'un motif de rejet administrable. */
public enum MotifRejetPortee {
    /** Motif rattaché à un dossier spécifique (definition_key null). */
    DOSSIER,
    /** Motif applicable uniquement à un circuit donné (definition_key renseigné). */
    CIRCUIT,
    /** Motif global, applicable à tous les circuits. */
    TOUS
}
