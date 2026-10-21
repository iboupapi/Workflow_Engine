package sn.gouv.mfp.workflow.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.definition.EntryPoint;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.exception.WorkflowForbiddenException;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;

/**
 * Contrôle d'accès à l'<strong>initiation</strong> d'un dossier (cahier de recette, point 2
 * et MOT-04) : {@code /start} n'est permis qu'à une identité dont un rôle est responsable de
 * l'étape de départ effective, et dont la condition d'éligibilité du point d'entrée est
 * satisfaite.
 * <p>
 * <strong>Sélection du point d'entrée (MOT-04)</strong> — un point d'entrée est éligible
 * lorsque son rôle fait partie des rôles du jeton ET que sa condition est vraie sur les
 * variables de création :
 * <ul>
 *   <li>un seul point d'entrée éligible : c'est l'étape de départ (aucune saisie exigée) ;</li>
 *   <li>plusieurs : le client doit nommer l'étape ({@code startStepKey}), à choisir parmi les
 *   éligibles — sans choix, 400 accompagné de la liste ; un choix hors liste est refusé ;</li>
 *   <li>aucun : 403 si le rôle n'est pas autorisé, 400 s'il manque une variable nécessaire à
 *   l'évaluation de la condition ;</li>
 *   <li>circuit sans point d'entrée déclaré : repli sur la première étape START (héritage).</li>
 * </ul>
 * Le moteur ne démarre <strong>jamais</strong> « par défaut » sur une étape alors qu'un
 * point d'entrée éligible existe : il faut soit un candidat unique, soit un choix explicite.
 * <p>
 * Le contrôle de <strong>transition</strong> est réalisé, quant à lui, sous le verrou
 * pessimiste dans {@link WorkflowExecutionService} (atomicité contrôle/action). Ce service
 * ne porte que la vérification d'initiation, où aucune ligne n'existe encore.
 */
@Service
@Transactional(readOnly = true)
public class WorkflowAuthorizationService {

    /** Rôle d'administration : administre et supervise, ne valide jamais une étape. */
    public static final String ADMIN_ROLE = StepRoleAuthority.ADMIN_ROLE;

    private final WorkflowExecutionService executionService;
    private final ConditionEvaluatorService conditionEvaluator;

    public WorkflowAuthorizationService(
            WorkflowExecutionService executionService,
            ConditionEvaluatorService conditionEvaluator) {
        this.executionService = executionService;
        this.conditionEvaluator = conditionEvaluator;
    }

    /** Autorise l'initiation et renvoie l'étape de départ effective, sinon 403/400. */
    public String authorizeStart(String definitionKey, String startStepKey, Viewer viewer) {
        return authorizeStart(definitionKey, startStepKey, viewer, Map.of());
    }

    /**
     * Autorise l'initiation avec évaluation des conditions SpEL des points d'entrée (MOT-04)
     * et renvoie l'étape de départ effective : c'est cette valeur qui doit être utilisée pour
     * créer le dossier, afin que le contrôle et l'action portent sur la même étape.
     */
    public String authorizeStart(
            String definitionKey,
            String startStepKey,
            Viewer viewer,
            Map<String, Object> variables) {
        WorkflowDefinition definition = executionService.latestDefinition(definitionKey);
        List<EntryPoint> entryPoints = definition.getEntryPoints() != null
                ? definition.getEntryPoints()
                : List.of();
        Map<String, Object> data = variables != null ? variables : Map.of();

        if (startStepKey != null && !startStepKey.isBlank()) {
            WorkflowStep step = executionService.resolveStartStep(definition, startStepKey);
            StepRoleAuthority.require(step, viewer.roles(), "initier un dossier à l'étape");
            requireConditions(conditionsOf(entryPoints, startStepKey, viewer), data, startStepKey);
            return startStepKey;
        }

        List<String> declaredForRole = entryPoints.stream()
                .filter(entry -> entry != null && entry.role() != null && !entry.role().isBlank())
                .filter(entry -> !ADMIN_ROLE.equalsIgnoreCase(entry.role().trim()))
                .filter(entry -> viewer.roles() != null && viewer.roles().contains(entry.role()))
                .map(EntryPoint::startStepKey)
                .filter(key -> key != null && !key.isBlank())
                .distinct()
                .toList();

        if (declaredForRole.isEmpty()) {
            // Circuit sans point d'entrée pour ces rôles : repli historique sur la première
            // étape START, dont les rôles responsables restent exigés.
            WorkflowStep fallback = executionService.resolveStartStep(definition, null);
            StepRoleAuthority.require(fallback, viewer.roles(), "initier un dossier à l'étape");
            return fallback.getStepKey();
        }

        List<String> eligible = new ArrayList<>();
        List<String> missingVariables = new ArrayList<>();
        for (String candidate : declaredForRole) {
            Verdict verdict = verdict(conditionsOf(entryPoints, candidate, viewer), data);
            if (verdict == Verdict.ALLOW) {
                eligible.add(candidate);
            } else if (verdict == Verdict.MISSING) {
                missingVariables.add(candidate);
            }
        }

        if (eligible.size() == 1) {
            String selected = eligible.get(0);
            WorkflowStep step = executionService.resolveStartStep(definition, selected);
            StepRoleAuthority.require(step, viewer.roles(), "initier un dossier à l'étape");
            return selected;
        }
        if (eligible.isEmpty()) {
            if (!missingVariables.isEmpty()) {
                throw new WorkflowValidationException("Variables manquantes pour évaluer les "
                        + "conditions des points d'entrée " + missingVariables
                        + " : renseigner les variables de création du dossier.");
            }
            throw new WorkflowForbiddenException("Aucun point d'entrée applicable : aucune "
                    + "condition d'éligibilité n'est satisfaite pour vos rôles "
                    + viewer.roles() + ".");
        }
        throw new WorkflowValidationException("Plusieurs points d'entrée applicables ("
                + String.join(", ", eligible) + ") : préciser l'étape de départ (startStepKey).");
    }

    /** Conditions du point d'entrée pour l'étape donnée et les rôles du demandeur. */
    private static List<String> conditionsOf(
            List<EntryPoint> entryPoints, String startStepKey, Viewer viewer) {
        return entryPoints.stream()
                .filter(entry -> entry != null && startStepKey.equals(entry.startStepKey()))
                .filter(entry -> entry.role() != null && viewer.roles() != null
                        && viewer.roles().contains(entry.role()))
                .map(EntryPoint::condition)
                .filter(condition -> condition != null && !condition.isBlank())
                .toList();
    }

    /** Étape explicitement demandée : chaque condition applicable doit être satisfaite. */
    private void requireConditions(
            List<String> conditions, Map<String, Object> variables, String startStepKey) {
        for (String condition : conditions) {
            Verdict verdict = verdict(List.of(condition), variables);
            if (verdict == Verdict.MISSING) {
                throw new WorkflowValidationException("Variables manquantes pour évaluer la "
                        + "condition du point d'entrée '" + startStepKey + "' : "
                        + SpelSecurityValidator.referencedKeys(condition) + ".");
            }
            if (verdict == Verdict.DENY) {
                throw new WorkflowForbiddenException("Condition d'accès au point d'entrée '"
                        + startStepKey + "' non satisfaite.");
            }
        }
    }

    private Verdict verdict(List<String> conditions, Map<String, Object> variables) {
        for (String condition : conditions) {
            boolean satisfied;
            try {
                satisfied = Boolean.TRUE.equals(
                        conditionEvaluator.evaluateStrict(condition, variables));
            } catch (RuntimeException e) {
                // Condition non évaluable faute de données exploitables (type inattendu…).
                return Verdict.MISSING;
            }
            if (!satisfied) {
                boolean absent = SpelSecurityValidator.referencedKeys(condition).stream()
                        .anyMatch(key -> variables == null || !variables.containsKey(key));
                return absent ? Verdict.MISSING : Verdict.DENY;
            }
        }
        return Verdict.ALLOW;
    }

    /** Verdict d'un ensemble de conditions : accordé, refusé, ou données manquantes. */
    private enum Verdict {
        ALLOW,
        DENY,
        MISSING
    }
}
