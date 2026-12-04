package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Exécuteur de l'effet interne {@code SET_HANDLER} (équivalent à {@code setsHandler: true}).
 * Mémorise l'acteur et l'étape d'origine du traitement sur l'instance.
 */
@Component
public class SetHandlerEffectExecutor implements WorkflowEffectExecutor {

    @Override
    public String effectType() {
        return "SET_HANDLER";
    }

    @Override
    public void execute(WorkflowInstance instance, WorkflowTransition transition, Map<String, Object> params, String actorId) {
        if (instance.getHandlerActorId() == null && actorId != null) {
            instance.setHandlerActorId(actorId);
        }
        if (instance.getHandlerStepKey() == null && transition.getSourceStep() != null) {
            instance.setHandlerStepKey(transition.getSourceStep().getStepKey());
        }
    }
}
