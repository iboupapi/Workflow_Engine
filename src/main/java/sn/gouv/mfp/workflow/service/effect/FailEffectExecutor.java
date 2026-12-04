package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Exécuteur d'effet de test pour simuler un échec d'exécution et tester le rollback transactionnel.
 */
@Component
public class FailEffectExecutor implements WorkflowEffectExecutor {

    @Override
    public String effectType() {
        return "FAIL_EFFECT";
    }

    @Override
    public void execute(
            WorkflowInstance instance,
            WorkflowTransition transition,
            Map<String, Object> params,
            String actorId) {
        throw new RuntimeException("Simulated effect execution failure");
    }
}
