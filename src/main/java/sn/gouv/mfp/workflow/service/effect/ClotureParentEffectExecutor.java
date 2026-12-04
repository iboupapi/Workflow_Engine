package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;

/**
 * Exécuteur de l'effet {@code CLOTURE_PARENT} (Sprint 6, BF-25/BF-26) : exécuté sur la
 * transition finale du projet enfant (station finale), il délivre le projet
 * ({@code DELIVRE}) et clôt le dossier parent ({@code CLOTURE}).
 * <p>
 * <strong>Atomicité</strong> : l'effet s'exécute dans la transaction de la transition
 * de l'enfant. Le parent est verrouillé en écriture ({@code SELECT ... FOR UPDATE}) —
 * le verrou de l'enfant étant déjà détenu par {@code executeTransition}, le couple
 * (enfant verrouillé puis parent verrouillé) est acquis dans un ordre unique :
 * aucun interblocrage n'est possible, un parent en {@code LETTRE} étant rejeté à la
 * garde de statut avant de pouvoir verrouiller qui que ce soit.
 * <p>
 * Si un effet ultérieur (ou la génération du document) échoue, toute la transaction
 * est annulée : ni le projet ni le parent ne sont modifiés en base.
 */
@Component
public class ClotureParentEffectExecutor implements WorkflowEffectExecutor {

    private final WorkflowInstanceRepository instances;
    private final WorkflowHistoryRepository histories;

    public ClotureParentEffectExecutor(
            WorkflowInstanceRepository instances,
            WorkflowHistoryRepository histories) {
        this.instances = instances;
        this.histories = histories;
    }

    @Override
    public String effectType() {
        return "CLOTURE_PARENT";
    }

    @Override
    public void execute(
            WorkflowInstance instance,
            WorkflowTransition transition,
            Map<String, Object> params,
            String actorId) {
        if (instance.getParentInstance() == null) {
            throw new WorkflowValidationException(
                    "Effet CLOTURE_PARENT : le dossier '" + instance.getId()
                            + "' n'a aucun dossier parent à clôturer.");
        }
        UUID parentId = instance.getParentInstance().getId();

        // Verrou pessimiste sur le parent (l'enfant est déjà verrouillé par executeTransition).
        WorkflowInstance parent = instances.findByIdWithLock(parentId)
                .orElseThrow(() -> new WorkflowValidationException(
                        "Effet CLOTURE_PARENT : dossier parent '" + parentId + "' introuvable."));

        // Projet délivré : surcharge du COMPLETED posé par la cible END.
        instance.setStatus(InstanceStatus.DELIVRE);

        // Dossier parent clôturé — même transaction que la délivrance.
        parent.setStatus(InstanceStatus.CLOTURE);

        // Trace d'audit de la clôture sur le parent (étape inchangée).
        WorkflowHistory history = new WorkflowHistory();
        history.setInstance(parent);
        history.setAction("CLOTURE");
        history.setFromStep(parent.getCurrentStepKey());
        history.setToStep(parent.getCurrentStepKey());
        history.setActorId(actorId != null ? actorId : instance.getInitiatorId());
        histories.save(history);
    }
}
