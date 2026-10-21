package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.service.dto.StepScopeDTO;

class StepScopeConfigTest {

    @Test
    void staticScope_isCanonicalized() {
        Map<String, Object> scope = StepScopeConfig.canonical(
                new StepScopeDTO(" static ", " DGFP ", " BUREAU_ACTES ", null, null),
                Set.of(),
                "DEPOT");

        assertThat(scope).isEqualTo(Map.of(
                "mode", "STATIC",
                "direction", "DGFP",
                "bureau", "BUREAU_ACTES"));
    }

    @Test
    void inheritedScope_hasNoOtherField() {
        Map<String, Object> scope = StepScopeConfig.canonical(
                new StepScopeDTO("INHERITED", null, null, null, null), Set.of(), "DEPOT");

        assertThat(scope).isEqualTo(Map.of("mode", "INHERITED"));
    }

    @Test
    void dynamicScope_normalizesExpressions() {
        Map<String, Object> scope = StepScopeConfig.canonical(
                new StepScopeDTO(
                        "PAYLOAD_DYNAMIC",
                        null,
                        null,
                        "variables['directionDestinataire']",
                        "#variables['bureauDestinataire']"),
                Set.of("directionDestinataire", "bureauDestinataire"),
                "DEPOT");

        assertThat(scope).isEqualTo(Map.of(
                "mode", "PAYLOAD_DYNAMIC",
                "direction_expression", "#variables['directionDestinataire']",
                "bureau_expression", "#variables['bureauDestinataire']"));
    }

    @Test
    void unknownMode_isRejected() {
        assertThatThrownBy(() -> StepScopeConfig.canonical(
                        new StepScopeDTO("MAGIQUE", null, null, null, null), Set.of(), "DEPOT"))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("mode inconnu");
    }

    @Test
    void staticWithoutDirection_isRejected() {
        assertThatThrownBy(() -> StepScopeConfig.canonical(
                        new StepScopeDTO("STATIC", " ", null, null, null), Set.of(), "DEPOT"))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("direction");
    }

    @Test
    void inheritedWithDirection_isRejected() {
        assertThatThrownBy(() -> StepScopeConfig.canonical(
                        new StepScopeDTO("INHERITED", "DGFP", null, null, null),
                        Set.of(),
                        "DEPOT"))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("interdit")
                .hasMessageContaining("direction");
    }

    @Test
    void dynamicWithUndeclaredVariable_isRejected() {
        assertThatThrownBy(() -> StepScopeConfig.canonical(
                        new StepScopeDTO(
                                "PAYLOAD_DYNAMIC", null, null, "#variables['inconnue']", null),
                        Set.of("directionDestinataire"),
                        "DEPOT"))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("direction_expression");
    }
}
