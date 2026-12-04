package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Exécuteur de l'effet {@code RECORD_REJECT} (BF-16, Sprint 5) : marque le dossier
 * comme objet d'un traitement de type REJET. L'écriture de l'historique
 * ({@code WorkflowExecutionService}) lit les clés réservées posées ici pour
 * renseigner {@code treatment_type} et {@code rejection_reason_code}.
 * <p>
 * Le code du motif de rejet peut venir de deux sources (par ordre de priorité) :
 * <ol>
 *   <li>les paramètres de l'effet dans le YAML ({@code params.reasonCode}) ;</li>
 *   <li>les variables du dossier (clé {@code _rejectionReasonCode}), typiquement
 *       transmises par l'API via {@code TransitionRequest.rejectionReasonCode}.</li>
 * </ol>
 */
@Component
public class RecordRejectEffectExecutor implements WorkflowEffectExecutor {

    /** Clé réservée posée dans les variables du dossier par l'effet RECORD_REJECT. */
    public static final String TREATMENT_TYPE_VARIABLE = "_treatmentType";

    /** Clé réservée portant le code du motif de rejet sélectionné. */
    public static final String REJECTION_REASON_VARIABLE = "_rejectionReasonCode";

    @Override
    public String effectType() {
        return "RECORD_REJECT";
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
        instance.getVariables().put(TREATMENT_TYPE_VARIABLE, "REJET");
        // Priorité aux paramètres YAML, sinon la variable déjà présente (API).
        if (params != null && params.get("reasonCode") != null) {
            instance.getVariables().put(REJECTION_REASON_VARIABLE, params.get("reasonCode"));
        }
    }
}
