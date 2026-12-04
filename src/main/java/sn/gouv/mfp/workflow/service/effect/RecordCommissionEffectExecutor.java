package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Exécuteur de l'effet {@code RECORD_COMMISSION} (BF-16, Sprint 5) : marque le dossier
 * comme objet d'un traitement de type COMMISSION. L'écriture de l'historique
 * ({@code WorkflowExecutionService}) lit la clé réservée posée ici pour renseigner
 * {@code treatment_type}.
 */
@Component
public class RecordCommissionEffectExecutor implements WorkflowEffectExecutor {

    @Override
    public String effectType() {
        return "RECORD_COMMISSION";
    }

    @Override
    public void execute(
            WorkflowInstance instance,
            WorkflowTransition transition,
            Map<String, Object> params,
            String actorId) {
        if (instance.getVariables() == null) {
            return;
        }
        instance.getVariables().put(RecordRejectEffectExecutor.TREATMENT_TYPE_VARIABLE, "COMMISSION");
    }
}
