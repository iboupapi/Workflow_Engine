package sn.gouv.mfp.workflow.service.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Périmètre declaré sur une étape du circuit (studio no-code).
 * <p>
 * Le bloc YAML est reconnu et conservé tel quel dans la définition (colonne JSONB) ;
 * il n'est pas encore appliqué par le moteur d'exécution. Les champs autorisés dépendent
 * du mode :
 * <ul>
 *   <li>{@code INHERITED} : aucun champ de périmètre ;</li>
 *   <li>{@code STATIC} : {@code direction} obligatoire, {@code bureau} facultatif ;</li>
 *   <li>{@code PAYLOAD_DYNAMIC} : {@code direction_expression} obligatoire,
 *       {@code bureau_expression} facultative.</li>
 * </ul>
 */
public record StepScopeDTO(
        String mode,
        String direction,
        String bureau,
        @JsonProperty("direction_expression") String directionExpression,
        @JsonProperty("bureau_expression") String bureauExpression) {
}
