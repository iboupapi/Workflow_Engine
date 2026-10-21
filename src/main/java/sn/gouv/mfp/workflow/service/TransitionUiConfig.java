package sn.gouv.mfp.workflow.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import sn.gouv.mfp.workflow.service.dto.WorkflowConfigDTO.CommentConfigDTO;
import sn.gouv.mfp.workflow.service.dto.WorkflowConfigDTO.UiConfigDTO;

/**
 * Canonicalisation du bloc {@code ui} d'une transition (studio no-code).
 * <p>
 * Le même formulaire est utilisé pour l'empreinte d'import (une modification de libellé,
 * de tonalité, de confirmation, de motif ou de modale crée une nouvelle version du circuit)
 * et pour la persistance JSONB (seules les clés renseignées sont écrites, l'ordre est stable).
 */
public final class TransitionUiConfig {

    /** Tonalités acceptées : elles déterminent la couleur du bouton dans la console. */
    public static final List<String> TONES = List.of("success", "danger", "warning", "info", "neutral");

    private TransitionUiConfig() {
    }

    /**
     * Modèle canonique trié (labels et listes normalisés) ; {@code null} si aucune
     * configuration n'est fournie. Deux configurations équivalentes donnent le même objet.
     */
    public static Map<String, Object> canonical(UiConfigDTO ui) {
        if (ui == null) {
            return null;
        }
        Map<String, Object> model = new TreeMap<>();
        putIfPresent(model, "label", trimToNull(ui.label()));
        putIfPresent(model, "tone", lower(trimToNull(ui.tone())));
        putIfPresent(model, "confirm", trimToNull(ui.confirm()));
        CommentConfigDTO comment = ui.comment();
        if (comment != null) {
            Map<String, Object> commentModel = new TreeMap<>();
            commentModel.put("required", Boolean.TRUE.equals(comment.required()));
            if (comment.choices() != null) {
                commentModel.put("choices", comment.choices().stream()
                        .map(TransitionUiConfig::trimToNull)
                        .filter(choice -> choice != null)
                        .toList());
            }
            model.put("comment", commentModel);
        }
        if (Boolean.TRUE.equals(ui.imputation())) {
            model.put("imputation", true);
        }
        return model;
    }

    /** Forme persistée en JSONB : même contenu canonique, {@code null} si rien n'est configuré. */
    public static Map<String, Object> persisted(UiConfigDTO ui) {
        Map<String, Object> model = canonical(ui);
        if (model == null) {
            return null;
        }
        // Copie profonde pour ne jamais partager une structure triée mutable avec l'entité.
        Map<String, Object> copy = new LinkedHashMap<>();
        copy.putAll(model);
        if (model.get("comment") instanceof Map<?, ?> comment) {
            Map<String, Object> nested = new LinkedHashMap<>();
            comment.forEach((key, value) -> nested.put(String.valueOf(key),
                    value instanceof List<?> list ? new ArrayList<>(list) : value));
            copy.put("comment", nested);
        }
        return copy;
    }

    /** Vrai si la transition exige un motif (champ obligatoire ou liste de choix). */
    public static boolean commentRequired(Map<String, Object> uiConfig) {
        Map<String, Object> comment = commentOf(uiConfig);
        if (comment == null) {
            return false;
        }
        if (Boolean.TRUE.equals(comment.get("required"))) {
            return true;
        }
        List<?> choices = choicesOf(comment);
        return choices != null && !choices.isEmpty();
    }

    /** Motifs proposés à l'utilisateur (libre saisie toujours possible), vide sinon. */
    public static List<String> commentChoices(Map<String, Object> uiConfig) {
        List<?> choices = choicesOf(commentOf(uiConfig));
        if (choices == null) {
            return List.of();
        }
        return choices.stream().map(String::valueOf).toList();
    }

    /** Vrai si la transition ouvre la modale d'imputation (destinataire obligatoire). */
    public static boolean imputation(Map<String, Object> uiConfig) {
        return uiConfig != null && Boolean.TRUE.equals(uiConfig.get("imputation"));
    }

    private static Map<String, Object> commentOf(Map<String, Object> uiConfig) {
        if (uiConfig == null || !(uiConfig.get("comment") instanceof Map<?, ?> raw)) {
            return null;
        }
        Map<String, Object> comment = new LinkedHashMap<>();
        raw.forEach((key, value) -> comment.put(String.valueOf(key), value));
        return comment;
    }

    private static List<?> choicesOf(Map<String, Object> comment) {
        if (comment == null || !(comment.get("choices") instanceof List<?> choices)) {
            return null;
        }
        return choices;
    }

    private static void putIfPresent(Map<String, Object> model, String key, String value) {
        if (value != null) {
            model.put(key, value);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String lower(String value) {
        return value == null ? null : value.toLowerCase();
    }
}
