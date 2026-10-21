package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import sn.gouv.mfp.workflow.domain.definition.EntryPoint;
import sn.gouv.mfp.workflow.domain.definition.StepType;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.exception.InvalidEntryPointException;
import sn.gouv.mfp.workflow.exception.WorkflowForbiddenException;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;

/**
 * MOT-04 : le point d'entrée est celui dont le rôle est porté par le jeton ET dont la
 * condition est satisfaite sur les variables de création. Un seul candidat : départ direct ;
 * plusieurs : choix explicite exigé (400 avec la liste) ; aucun : 403 (rôle non autorisé ou
 * condition non satisfaite) ou 400 (variable manquante). Jamais de démarrage « par défaut »
 * sur une étape alors qu'un point d'entrée est éligible.
 */
class WorkflowEntryPointSelectionTest {

    private static final String KEY = "CIRCUIT";

    private final WorkflowExecutionService execution = Mockito.mock(WorkflowExecutionService.class);
    private final WorkflowAuthorizationService authorization =
            new WorkflowAuthorizationService(execution, new ConditionEvaluatorService());

    private final Map<String, WorkflowStep> steps = new LinkedHashMap<>();

    @BeforeEach
    void stubDefinition() {
        WorkflowDefinition definition = definition(
                List.of(
                        new EntryPoint("AGENT_BUREAU", "AGENT_BUREAU", "#variables['circuit'] == 'COURT'"),
                        new EntryPoint("CHEF_DIVISION", "CHEF_DIVISION", "#variables['circuit'] == 'PLUS_LONG'")),
                List.of(
                        step("AGENT_BUREAU", "AGENT_BUREAU"),
                        step("CHEF_DIVISION", "CHEF_DIVISION"),
                        step("S_VISA", "S_VISA")));
        when(execution.latestDefinition(KEY)).thenReturn(definition);
        when(execution.resolveStartStep(eq(definition), anyString()))
                .thenAnswer(call -> steps.get(call.getArgument(1)));
        when(execution.resolveStartStep(eq(definition), isNull()))
                .thenAnswer(call -> steps.get("AGENT_BUREAU"));
    }

    @Test
    void singleEligibleEntryPoint_isSelectedWithoutChoice() {
        assertThat(authorization.authorizeStart(
                        KEY, null, viewer(Set.of("AGENT_BUREAU")), Map.of("circuit", "COURT")))
                .isEqualTo("AGENT_BUREAU");
        assertThat(authorization.authorizeStart(
                        KEY, null, viewer(Set.of("CHEF_DIVISION")), Map.of("circuit", "PLUS_LONG")))
                .isEqualTo("CHEF_DIVISION");
    }

    @Test
    void conditionNotSatisfied_forAnAuthorizedRole_isRefused403() {
        assertThatThrownBy(() -> authorization.authorizeStart(
                        KEY, null, viewer(Set.of("AGENT_BUREAU")), Map.of("circuit", "PLUS_LONG")))
                .isInstanceOf(WorkflowForbiddenException.class);
    }

    @Test
    void missingCreationVariable_isRefused400() {
        assertThatThrownBy(() -> authorization.authorizeStart(
                        KEY, null, viewer(Set.of("AGENT_BUREAU")), Map.of()))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("Variables manquantes");
    }

    @Test
    void severalEligibleEntryPoints_requireAnExplicitChoice() {
        WorkflowDefinition ambiguous = definition(
                List.of(
                        new EntryPoint("AGENT_BUREAU", "AGENT_BUREAU"),
                        new EntryPoint("CHEF_DIVISION", "CHEF_DIVISION")),
                List.of(
                        step("AGENT_BUREAU", "AGENT_BUREAU"),
                        step("CHEF_DIVISION", "CHEF_DIVISION")));
        when(execution.latestDefinition("AMBIGU")).thenReturn(ambiguous);
        when(execution.resolveStartStep(eq(ambiguous), anyString()))
                .thenAnswer(call -> steps.get(call.getArgument(1)));
        Viewer twoRoles = viewer(Set.of("AGENT_BUREAU", "CHEF_DIVISION"));

        assertThatThrownBy(() -> authorization.authorizeStart("AMBIGU", null, twoRoles, Map.of()))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("AGENT_BUREAU")
                .hasMessageContaining("CHEF_DIVISION")
                .hasMessageContaining("préciser");

        // Le client peut alors nommer l'étape, à condition qu'elle reste éligible.
        assertThat(authorization.authorizeStart("AMBIGU", "CHEF_DIVISION", twoRoles, Map.of()))
                .isEqualTo("CHEF_DIVISION");
    }

    @Test
    void explicitStepOutsideTheEntryPoints_isRefused() {
        WorkflowDefinition definition = execution.latestDefinition(KEY);
        when(execution.resolveStartStep(definition, "S_VISA"))
                .thenThrow(new InvalidEntryPointException("absent des entryPoints"));

        assertThatThrownBy(() -> authorization.authorizeStart(
                        KEY, "S_VISA", viewer(Set.of("AGENT_BUREAU")), Map.of("circuit", "COURT")))
                .isInstanceOf(InvalidEntryPointException.class);
    }

    @Test
    void explicitStepWithUnsatisfiedCondition_isRefused403() {
        assertThatThrownBy(() -> authorization.authorizeStart(
                        KEY, "CHEF_DIVISION", viewer(Set.of("CHEF_DIVISION")),
                        Map.of("circuit", "COURT")))
                .isInstanceOf(WorkflowForbiddenException.class);
    }

    @Test
    void roleWithoutEntryPoint_cannotInitiate() {
        // S_VISA n'est pas un point d'entrée : le repli sur la première étape START
        // échoue sur ses rôles responsables (AGENT_BUREAU).
        assertThatThrownBy(() -> authorization.authorizeStart(
                        KEY, null, viewer(Set.of("S_VISA")), Map.of("circuit", "COURT")))
                .isInstanceOf(WorkflowForbiddenException.class);
    }

    @Test
    void circuitWithoutEntryPoints_keepsTheLegacyFirstStartStep() {
        WorkflowDefinition legacy = definition(List.of(),
                List.of(step("AGENT_BUREAU", "AGENT_BUREAU")));
        when(execution.latestDefinition("LEGACY")).thenReturn(legacy);
        when(execution.resolveStartStep(eq(legacy), isNull()))
                .thenAnswer(call -> steps.get("AGENT_BUREAU"));

        assertThat(authorization.authorizeStart(
                        "LEGACY", null, viewer(Set.of("AGENT_BUREAU")), Map.of()))
                .isEqualTo("AGENT_BUREAU");
    }

    private WorkflowDefinition definition(List<EntryPoint> entryPoints, List<WorkflowStep> steps) {
        WorkflowDefinition definition = new WorkflowDefinition();
        definition.setKey(KEY);
        definition.setVersion(1);
        definition.setName("Circuit de test");
        definition.setEntryPoints(entryPoints);
        for (WorkflowStep step : steps) {
            step.setDefinition(definition);
            this.steps.put(step.getStepKey(), step);
        }
        return definition;
    }

    private static WorkflowStep step(String key, String owner) {
        WorkflowStep step = new WorkflowStep();
        step.setStepKey(key);
        step.setType(StepType.TASK);
        step.setOwners(List.of(owner));
        return step;
    }

    private static Viewer viewer(Set<String> roles) {
        return new Viewer("test:agent-01", roles, false);
    }
}
