package sn.gouv.mfp.workflow.service.document;

import java.util.List;

/**
 * Contenu du document final : ce qui est imprimé, sans logique de mise en page.
 * Les valeurs proviennent du dossier et de la demande ; rien n'est inventé (les champs
 * absents sont omis par le service appelant).
 */
record ActDocument(
        String country,
        String ministry,
        String title,
        String number,
        String dossierId,
        String initiator,
        String circuit,
        String decisionDate,
        List<Field> fields,
        List<String> trail,
        String mention) {

    /** Ligne « libellé : valeur » du corps du document. */
    record Field(String label, String value) {
    }
}
