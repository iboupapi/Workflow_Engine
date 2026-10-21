package sn.gouv.mfp.workflow.service;

import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Résout le périmètre organisationnel effectif d'une étape : direction et bureau que doivent
 * porter l'agent pour voir le dossier dans sa bannette et agir dessus.
 * <p>
 * Le mode {@code INHERITED} (ou l'absence de bloc) reprend le périmètre du dossier ; {@code STATIC}
 * fixe les codes déclarés ; {@code PAYLOAD_DYNAMIC} évalue les expressions SpEL contre les
 * variables du dossier. Un périmètre non résoluble (expression absente, variable manquante,
 * mode inconnu) est refusé par défaut : il ne doit jamais élargir l'accès.
 */
@Service
public class StepScopeResolver {

    private final ConditionEvaluatorService conditionEvaluator;

    public StepScopeResolver(ConditionEvaluatorService conditionEvaluator) {
        this.conditionEvaluator = conditionEvaluator;
    }

    /** Périmètre effectif : {@code direction}/{@code bureau} nuls = aucune contrainte de ce type. */
    public record Scope(String direction, String bureau, boolean resolvable) {

        public static final Scope UNRESTRICTED = new Scope(null, null, true);

        public static final Scope UNRESOLVABLE = new Scope(null, null, false);

        /** L'agent portant ce périmètre peut-il traiter l'étape ? */
        public boolean permits(String actorDirection, String actorBureau) {
            if (!resolvable) {
                return false;
            }
            if (direction != null && !direction.equals(actorDirection)) {
                return false;
            }
            return bureau == null || bureau.equals(actorBureau);
        }
    }

    public Scope resolve(WorkflowStep step, WorkflowInstance instance) {
        return resolve(
                step != null ? step.getScopeConfig() : null,
                instance != null ? instance.getVariables() : Map.of(),
                instance != null ? instance.getScopeDirection() : null,
                instance != null ? instance.getScopeBureau() : null);
    }

    public Scope resolve(
            Map<String, Object> scopeConfig,
            Map<String, Object> variables,
            String inheritedDirection,
            String inheritedBureau) {
        if (scopeConfig == null) {
            return inherited(inheritedDirection, inheritedBureau);
        }
        String mode = text(scopeConfig.get("mode"));
        if (mode == null) {
            return inherited(inheritedDirection, inheritedBureau);
        }
        return switch (mode.toUpperCase(Locale.ROOT)) {
            case StepScopeConfig.INHERITED -> inherited(inheritedDirection, inheritedBureau);
            case StepScopeConfig.STATIC -> staticScope(scopeConfig);
            case StepScopeConfig.PAYLOAD_DYNAMIC -> dynamicScope(scopeConfig, variables);
            default -> Scope.UNRESOLVABLE;
        };
    }

    private static Scope inherited(String direction, String bureau) {
        return new Scope(text(direction), text(bureau), true);
    }

    private static Scope staticScope(Map<String, Object> scopeConfig) {
        String direction = text(scopeConfig.get("direction"));
        if (direction == null) {
            return Scope.UNRESOLVABLE;
        }
        return new Scope(direction, text(scopeConfig.get("bureau")), true);
    }

    private Scope dynamicScope(Map<String, Object> scopeConfig, Map<String, Object> variables) {
        String direction;
        try {
            direction = text(conditionEvaluator.evaluateText(
                    stringValue(scopeConfig.get("direction_expression")), variables));
        } catch (RuntimeException e) {
            return Scope.UNRESOLVABLE;
        }
        if (direction == null) {
            return Scope.UNRESOLVABLE;
        }

        String bureau = null;
        String bureauExpression = stringValue(scopeConfig.get("bureau_expression"));
        if (bureauExpression != null) {
            try {
                bureau = text(conditionEvaluator.evaluateText(bureauExpression, variables));
            } catch (RuntimeException e) {
                return Scope.UNRESOLVABLE;
            }
        }
        return new Scope(direction, bureau, true);
    }

    private static String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static String text(Object value) {
        return stringValue(value);
    }
}
