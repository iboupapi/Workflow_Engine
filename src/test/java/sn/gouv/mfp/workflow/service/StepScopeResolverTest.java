package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StepScopeResolverTest {

    private StepScopeResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new StepScopeResolver(new ConditionEvaluatorService());
    }

    @Test
    void absentScope_inheritsDossierPerimeter() {
        StepScopeResolver.Scope scope = resolver.resolve(
                null, Map.of(), "DGFP", "BUREAU_SOLDE");

        assertThat(scope.permits("DGFP", "BUREAU_SOLDE")).isTrue();
        assertThat(scope.permits("DGTCP", "BUREAU_SOLDE")).isFalse();
        assertThat(scope.permits("DGFP", "BUREAU_RECRUTEMENT")).isFalse();
    }

    @Test
    void inheritedScope_inheritsDossierPerimeter() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of("mode", "INHERITED"), Map.of(), "DGFP", "BUREAU_SOLDE");

        assertThat(scope.permits("DGFP", "BUREAU_SOLDE")).isTrue();
        assertThat(scope.permits("DGTCP", null)).isFalse();
    }

    @Test
    void staticScope_overridesDossierPerimeter() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of("mode", "STATIC", "direction", "DGFP", "bureau", "BUREAU_ACTES"),
                Map.of(),
                "DGTCP",
                "BUREAU_RECRUTEMENT");

        assertThat(scope.permits("DGFP", "BUREAU_ACTES")).isTrue();
        assertThat(scope.permits("DGTCP", "BUREAU_RECRUTEMENT")).isFalse();
    }

    @Test
    void staticScopeWithoutBureau_onlyRestrictsDirection() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of("mode", "STATIC", "direction", "DGFP"), Map.of(), null, null);

        assertThat(scope.permits("DGFP", "BUREAU_ACTES")).isTrue();
        assertThat(scope.permits("DGFP", null)).isTrue();
        assertThat(scope.permits("DGTCP", "BUREAU_ACTES")).isFalse();
    }

    @Test
    void dynamicScope_usesDossierVariables() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of(
                        "mode", "PAYLOAD_DYNAMIC",
                        "direction_expression", "#variables['directionDestinataire']",
                        "bureau_expression", "#variables['bureauDestinataire']"),
                Map.of(
                        "directionDestinataire", "DGFP",
                        "bureauDestinataire", "BUREAU_SOLDE"),
                null,
                null);

        assertThat(scope.permits("DGFP", "BUREAU_SOLDE")).isTrue();
        assertThat(scope.permits("DGFP", "BUREAU_ACTES")).isFalse();
        assertThat(scope.permits("DGTCP", "BUREAU_SOLDE")).isFalse();
    }

    @Test
    void dynamicScopeWithoutBureauExpression_onlyRestrictsDirection() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of(
                        "mode", "PAYLOAD_DYNAMIC",
                        "direction_expression", "#variables['directionDestinataire']"),
                Map.of("directionDestinataire", "DGFP"),
                null,
                null);

        assertThat(scope.permits("DGFP", "BUREAU_ACTES")).isTrue();
        assertThat(scope.permits("DGFP", null)).isTrue();
    }

    @Test
    void dynamicScope_withMissingVariable_isRefused() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of(
                        "mode", "PAYLOAD_DYNAMIC",
                        "direction_expression", "#variables['directionDestinataire']"),
                Map.of(),
                null,
                null);

        assertThat(scope.resolvable()).isFalse();
        assertThat(scope.permits("DGFP", null)).isFalse();
    }

    @Test
    void unknownMode_isRefused() {
        StepScopeResolver.Scope scope = resolver.resolve(
                Map.of("mode", "MAGIQUE"), Map.of(), "DGFP", null);

        assertThat(scope.resolvable()).isFalse();
        assertThat(scope.permits("DGFP", null)).isFalse();
    }
}
