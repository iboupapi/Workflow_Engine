package sn.gouv.mfp.workflow.service.document;

import java.util.UUID;

/** Dossier clôturé : le document final doit être produit dans la même transaction. */
public record InstanceCompletedEvent(UUID instanceId) {
}
