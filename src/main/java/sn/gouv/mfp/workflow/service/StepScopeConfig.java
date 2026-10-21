package sn.gouv.mfp.workflow.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.service.dto.StepScopeDTO;

/**
 * Normalisation et validation du bloc {@code scope:} porté par une étape.
 * <p>
 * Le périmètre est un contenu de définition : il est versionné avec le circuit, restitué
 * par l'API de lecture et appliqué par {@link StepScopeResolver} à la bannette comme au droit
 * d'agir. La validation garantit qu'un mode inconnu ou qu'un champ inutilisé ne passe pas en
 * silence.
 */
public final class StepScopeConfig {

    public static final String INHERITED = "INHERITED";
    public static final String STATIC = "STATIC";
    public static final String PAYLOAD_DYNAMIC = "PAYLOAD_DYNAMIC";

    public static final List<String> MODES = List.of(INHERITED, STATIC, PAYLOAD_DYNAMIC);

    /** Les directions et bureaux sont des codes, pas des libellés libres. */
    private static final int MAX_CODE_LENGTH = 128;

    private StepScopeConfig() {
    }

    /**
     * Valide le bloc et renvoie sa forme canonique persistée (mode en majuscules, champs
     * trimés, expressions SpEL normalisées). {@code null} signifie « aucun bloc scope ».
     *
     * @param scope             bloc déclaré dans le YAML, ou null
     * @param declaredVariables clés autorisées dans les expressions, ou null pour ne pas
     *                          contrôler les clés (empreinte)
     * @param stepKey           clé de l'étape, pour les messages
     */
    public static Map<String, Object> canonical(
            StepScopeDTO scope, Set<String> declaredVariables, String stepKey) {
        if (scope == null) {
            return null;
        }
        String where = stepKey == null || stepKey.isBlank()
                ? ""
                : " (étape '" + stepKey + "')";
        String mode = scope.mode() == null
                ? ""
                : scope.mode().trim().toUpperCase(Locale.ROOT);
        if (mode.isEmpty()) {
            throw invalid(where, "mode obligatoire (" + MODES + ")");
        }

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("mode", mode);
        switch (mode) {
            case INHERITED -> {
                rejectPresent(scope.direction(), "direction", mode, where);
                rejectPresent(scope.bureau(), "bureau", mode, where);
                rejectPresent(scope.directionExpression(), "direction_expression", mode, where);
                rejectPresent(scope.bureauExpression(), "bureau_expression", mode, where);
            }
            case STATIC -> {
                canonical.put("direction", requiredCode(scope.direction(), "direction", mode, where));
                String bureau = optionalCode(scope.bureau(), "bureau", where);
                if (bureau != null) {
                    canonical.put("bureau", bureau);
                }
                rejectPresent(scope.directionExpression(), "direction_expression", mode, where);
                rejectPresent(scope.bureauExpression(), "bureau_expression", mode, where);
            }
            case PAYLOAD_DYNAMIC -> {
                canonical.put("direction_expression", expression(
                        scope.directionExpression(), "direction_expression", declaredVariables, where));
                if (scope.bureauExpression() != null && !scope.bureauExpression().isBlank()) {
                    canonical.put("bureau_expression", expression(
                            scope.bureauExpression(), "bureau_expression", declaredVariables, where));
                }
                rejectPresent(scope.direction(), "direction", mode, where);
                rejectPresent(scope.bureau(), "bureau", mode, where);
            }
            default -> throw invalid(where,
                    "mode inconnu '" + scope.mode() + "' (" + MODES + " attendus)");
        }
        return canonical;
    }

    private static String requiredCode(String value, String field, String mode, String where) {
        if (value == null || value.isBlank()) {
            throw invalid(where, "champ '" + field + "' obligatoire en mode " + mode);
        }
        return optionalCode(value, field, where);
    }

    private static String optionalCode(String value, String field, String where) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_CODE_LENGTH) {
            throw invalid(where, "champ '" + field + "' trop long ("
                    + MAX_CODE_LENGTH + " caractères max)");
        }
        return trimmed;
    }

    private static String expression(
            String value,
            String field,
            Set<String> declaredVariables,
            String where) {
        if (value == null || value.isBlank()) {
            throw invalid(where, "champ '" + field + "' obligatoire en mode "
                    + PAYLOAD_DYNAMIC);
        }
        try {
            return SpelSecurityValidator.validate(value.trim(), declaredVariables);
        } catch (WorkflowValidationException e) {
            throw invalid(where, "champ '" + field + "' : " + e.getMessage());
        }
    }

    private static void rejectPresent(
            String value, String field, String mode, String where) {
        if (value != null && !value.isBlank()) {
            throw invalid(where, "champ '" + field + "' interdit en mode " + mode);
        }
    }

    private static WorkflowValidationException invalid(String where, String reason) {
        return new WorkflowValidationException(
                "YAML invalide : périmètre" + where + " : " + reason + ".");
    }
}
