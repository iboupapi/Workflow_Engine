package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Contrat d'un exécuteur d'effet déclaratif de transition.
 */
public interface WorkflowEffectExecutor {

    /** Type d'effet géré (ex. "SET_HANDLER", "ASSIGN_NUMBER", "GENERATE_DOCUMENT"). */
    String effectType();

    /** Exécute l'effet sur l'instance de workflow dans le cadre de la transition. */
    void execute(WorkflowInstance instance, WorkflowTransition transition, Map<String, Object> params, String actorId);
}
