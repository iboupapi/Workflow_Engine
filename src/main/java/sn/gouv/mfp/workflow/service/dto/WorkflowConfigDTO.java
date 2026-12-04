package sn.gouv.mfp.workflow.service.dto;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * Étape 5 — miroir Java de la configuration YAML d'un circuit.
 * Les champs inconnus sont REFUSÉS à l'import (une faute de frappe ne doit pas
 * désactiver une règle en silence) ; le champ fautif est nommé dans l'erreur 400.
 * Voir {@code YamlConfig} (FAIL_ON_UNKNOWN_PROPERTIES).
 */
public record WorkflowConfigDTO(
        DefinitionConfigDTO definition,
        SettingsConfigDTO settings,
        List<EntryPointConfigDTO> entryPoints,
        /** Variables de dossier déclarées (bloc obligatoire, recette 1.5) : clés autorisées dans
         *  les conditions SpEL, type contrôlé et caractère obligatoire dès la création (MOT-10). */
        List<VariableConfigDTO> variables,
        /** Configuration du document final rattachée au circuit (BF-30). */
        DocumentConfigDTO document,
        List<StepConfigDTO> steps,
        List<TransitionConfigDTO> transitions) {

    public record DefinitionConfigDTO(String key, String name, Integer version) {
    }

    public record SettingsConfigDTO(
            Integer maxActiveInstancesPerInitiator,
            Integer maxActiveInstancesPerType,
            List<ActiveInstanceLimitConfigDTO> activeInstanceLimits,
            String resumeStrategyDefault) {
    }

    /**
     * Plafond de dossiers actifs scopé par RÔLE initiateur et par type d'acte (MOT-05).
     * Il ne s'applique qu'aux initiateurs portant {@code role} ; les autres rôles ne sont
     * pas plafonnés par cette règle (ex. seul l'agent de bureau est plafonné, pas les chefs).
     */
    public record ActiveInstanceLimitConfigDTO(
            String role,
            Integer maxPerType,
            Integer maxPerInitiator) {
    }

    /**
     * Déclaration d'une variable de dossier (MOT-10) : clé, type contrôlé
     * ({@code string}, {@code number}, {@code boolean}, {@code date}) et caractère
     * obligatoire dès la création. {@code required} absent vaut {@code false}.
     */
    public record VariableConfigDTO(String key, String type, Boolean required) {
    }

    public record EntryPointConfigDTO(
            String role,
            @com.fasterxml.jackson.annotation.JsonAlias({"step"})
            String startStepKey,
            String condition) {
        public EntryPointConfigDTO(String role, String startStepKey) {
            this(role, startStepKey, null);
        }
    }

    public record StepConfigDTO(
            String key,
            String name,
            String type,
            List<String> requiredDataOnValidate,
            List<String> owners,
            /** Périmètre de l'étape (studio no-code) ; absent = comportement hérité. */
            StepScopeDTO scope) {
        public StepConfigDTO(
                String key,
                String name,
                String type,
                List<String> requiredDataOnValidate,
                List<String> owners) {
            this(key, name, type, requiredDataOnValidate, owners, null);
        }
    }

    public record TransitionConfigDTO(
            @com.fasterxml.jackson.annotation.JsonAlias({"from"})
            String source,
            String action,
            @com.fasterxml.jackson.annotation.JsonAlias({"to"})
            String target,
            String condition,
            /** Marqueur de traitement (setsHandler: true) : son franchissement mémorise l'acteur
             *  et l'étape d'origine, cible de RESPONSABLE_TRAITEMENT. */
            Boolean setsHandler,
            /** Présentation et comportement du bouton d'action (studio no-code) ; absent =
             *  valeurs par défaut dérivées du code d'action. */
            UiConfigDTO ui,
            /** Liste ordonnée des effets déclarés sur la transition. */
            List<EffectConfigDTO> effects) {
        public TransitionConfigDTO(String source, String action, String target, String condition) {
            this(source, action, target, condition, null, null, null);
        }

        public TransitionConfigDTO(
                String source, String action, String target, String condition, Boolean setsHandler) {
            this(source, action, target, condition, setsHandler, null, null);
        }

        public TransitionConfigDTO(
                String source, String action, String target, String condition, Boolean setsHandler, UiConfigDTO ui) {
            this(source, action, target, condition, setsHandler, ui, null);
        }
    }

    /**
     * Configuration du document final généré à la clôture (BF-30).
     */
    public record DocumentConfigDTO(
            String templateId,
            String numberPattern,
            String numberScope,
            Map<String, Object> fieldMapping,
            StampConfigDTO stamp,
            VerificationConfigDTO verification) {
    }

    /**
     * Configuration du cachet apposé sur le document final (BF-33).
     */
    public record StampConfigDTO(
            Boolean enabled,
            String imageKey,
            String position,
            String stepKey) {
    }

    /**
     * Configuration de la vérification publique par QR code (Sprint 8).
     */
    public record VerificationConfigDTO(
            Boolean enabled,
            String position) {
    }
    public record EffectConfigDTO(String type, Map<String, Object> params) {
        @JsonCreator
        public static EffectConfigDTO fromObjectOrString(Object value) {
            if (value instanceof String str) {
                return new EffectConfigDTO(str.trim(), Map.of());
            } else if (value instanceof Map<?, ?> map) {
                String type = map.containsKey("type") ? String.valueOf(map.get("type")).trim() : null;
                Map<String, Object> params = new HashMap<>();
                // Style imbriqué : `params: { workflowKey: ... }` (documenté params.xxx).
                if (map.get("params") instanceof Map<?, ?> nested) {
                    nested.forEach((k, v) -> {
                        if (k != null) {
                            params.put(String.valueOf(k), v);
                        }
                    });
                }
                // Style plat : les clés hors `type`/`params` sont des paramètres directs.
                map.forEach((k, v) -> {
                    if (!"type".equals(k) && !"params".equals(k) && k != null) {
                        params.put(String.valueOf(k), v);
                    }
                });
                return new EffectConfigDTO(type, params);
            }
            throw new IllegalArgumentException("Format d'effet invalide : " + value);
        }
    }

    /**
     * Configuration d'interface d'une action, portée par la transition.
     * <p>
     * Les mêmes transitions {@code (étape source, action)} partagent un seul bouton : elles
     * doivent donc porter une configuration identique (contrôlé à l'import). Les champs sont
     * tous facultatifs, la console applique un libellé et une tonalité par défaut.
     */
    public record UiConfigDTO(
            String label,
            String tone,
            String confirm,
            CommentConfigDTO comment,
            Boolean imputation) {
    }

    /** Motif attendu à l'action : obligatoire et/ou choisi dans une liste fermée. */
    public record CommentConfigDTO(Boolean required, List<String> choices) {
    }
}
