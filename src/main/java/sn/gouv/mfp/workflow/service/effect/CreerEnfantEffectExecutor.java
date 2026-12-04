package sn.gouv.mfp.workflow.service.effect;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.StepType;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;

/**
 * Exécuteur de l'effet {@code CREER_ENFANT} (Sprint 6, BF-20) : instancie un circuit
 * enfant (ex. « projet de lettre ») rattaché au dossier courant par
 * {@code parent_instance_id}.
 * <p>
 * L'enfant démarre à la première station ({@code EN_CIRCUIT}), hérite des variables,
 * du périmètre et de l'initiateur du parent. Le parent passe au statut
 * {@code LETTRE} : il est alors figé jusqu'à la délivrance de l'enfant
 * ({@code CLOTURE_PARENT}). Un dossier ne peut porter qu'un seul projet enfant —
 * la seconde tentative lève {@link WorkflowConflictException} avant toute écriture
 * (l'index unique partiel {@code uk_workflow_instance_one_child} arbitre aussi les
 * concurrences).
 */
@Component
public class CreerEnfantEffectExecutor implements WorkflowEffectExecutor {

    /** Paramètre YAML : clé du circuit à instancier (obligatoire). */
    public static final String WORKFLOW_KEY_PARAM = "workflowKey";

    /** Paramètre YAML : étape de départ imposée (facultatif, sinon première étape START). */
    public static final String START_STEP_PARAM = "startStep";

    private final WorkflowDefinitionRepository definitions;
    private final WorkflowStepRepository steps;
    private final WorkflowInstanceRepository instances;
    private final WorkflowHistoryRepository histories;

    public CreerEnfantEffectExecutor(
            WorkflowDefinitionRepository definitions,
            WorkflowStepRepository steps,
            WorkflowInstanceRepository instances,
            WorkflowHistoryRepository histories) {
        this.definitions = definitions;
        this.steps = steps;
        this.instances = instances;
        this.histories = histories;
    }

    @Override
    public String effectType() {
        return "CREER_ENFANT";
    }

    @Override
    public void execute(
            WorkflowInstance instance,
            WorkflowTransition transition,
            Map<String, Object> params,
            String actorId) {
        if (params == null || params.get(WORKFLOW_KEY_PARAM) == null
                || String.valueOf(params.get(WORKFLOW_KEY_PARAM)).isBlank()) {
            throw new WorkflowValidationException(
                    "Effet CREER_ENFANT : le paramètre 'workflowKey' est obligatoire.");
        }
        String workflowKey = String.valueOf(params.get(WORKFLOW_KEY_PARAM)).trim();

        // Un seul projet enfant par dossier parent (contrôle explicite avant toute écriture).
        if (instances.findByParentInstanceId(instance.getId()).isPresent()) {
            throw new WorkflowConflictException(
                    "Le dossier '" + instance.getId() + "' possède déjà un projet enfant : "
                            + "un seul projet est autorisé par dossier.");
        }

        WorkflowDefinition childDefinition = definitions.findByKey(workflowKey).stream()
                .max(Comparator.comparing(WorkflowDefinition::getVersion))
                .orElseThrow(() -> new WorkflowValidationException(
                        "CREER_ENFANT : circuit cible '" + workflowKey + "' introuvable."));

        WorkflowStep startStep = resolveStartStep(childDefinition, params);

        // Héritage du contexte parent vers l'enfant (périmètre, initiateur, données métier).
        WorkflowInstance child = new WorkflowInstance();
        child.setDefinition(childDefinition);
        child.setCurrentStepKey(startStep.getStepKey());
        child.setInitiatorId(instance.getInitiatorId());
        child.setScopeDirection(instance.getScopeDirection());
        child.setScopeBureau(instance.getScopeBureau());
        child.setStatus(InstanceStatus.EN_CIRCUIT);
        child.setVariables(instance.getVariables() != null
                ? new HashMap<>(instance.getVariables())
                : new HashMap<>());
        child.setParentInstance(instance);
        child = instances.save(child);

        WorkflowHistory history = new WorkflowHistory();
        history.setInstance(child);
        history.setAction("INITIATION");
        history.setFromStep(startStep.getStepKey());
        history.setToStep(startStep.getStepKey());
        history.setActorId(actorId != null ? actorId : instance.getInitiatorId());
        histories.save(history);

        // Le dossier parent attend désormais la délivrance du projet.
        instance.setStatus(InstanceStatus.LETTRE);
    }

    private WorkflowStep resolveStartStep(WorkflowDefinition childDefinition, Map<String, Object> params) {
        Object requested = params != null ? params.get(START_STEP_PARAM) : null;
        if (requested != null && !String.valueOf(requested).isBlank()) {
            String stepKey = String.valueOf(requested).trim();
            return steps.findByDefinitionIdAndStepKey(childDefinition.getId(), stepKey)
                    .orElseThrow(() -> new WorkflowValidationException(
                            "CREER_ENFANT : étape de départ '" + stepKey + "' introuvable dans '"
                                    + childDefinition.getKey() + "'."));
        }
        return steps.findByDefinitionId(childDefinition.getId()).stream()
                .filter(s -> s.getType() == StepType.START)
                .findFirst()
                .orElseThrow(() -> new WorkflowValidationException(
                        "CREER_ENFANT : le circuit '" + childDefinition.getKey()
                                + "' ne contient aucune étape START."));
    }
}
