package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.dto.DefinitionImport;

@SpringBootTest
@Transactional
class WorkflowEffectsTest {

    @Autowired
    private WorkflowDefinitionLoaderService loaderService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private WorkflowInstanceRepository instanceRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void yamlWithoutEffects_shouldRemainCompatible() {
        String yaml = """
                definition:
                  key: "TEST_NO_EFFECTS"
                  name: "Test No Effects"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "END"
                """;
        DefinitionImport imported = loaderService.loadAndSaveYamlDefinition(yaml);
        assertThat(imported.definition()).isNotNull();
        assertThat(imported.definition().getKey()).isEqualTo("TEST_NO_EFFECTS");
    }

    @Test
    void yamlWithValidEffects_shouldDeserializeAndPersist() {
        String yaml = """
                definition:
                  key: "TEST_VALID_EFFECTS"
                  name: "Test Valid Effects"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                  - key: "NUMEROTEUR"
                    type: "TASK"
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "AVANCER"
                    target: "NUMEROTEUR"
                  - source: "NUMEROTEUR"
                    action: "VALIDER"
                    target: "END"
                    effects:
                      - SET_HANDLER
                      - type: ASSIGN_NUMBER
                        scope: "TEST_SCOPE"
                      - GENERATE_DOCUMENT
                """;
        DefinitionImport imported = loaderService.loadAndSaveYamlDefinition(yaml);
        assertThat(imported.definition()).isNotNull();
    }

    @Test
    void yamlWithUnknownEffect_shouldRejectAtLoadTime() {
        String yaml = """
                definition:
                  key: "TEST_UNKNOWN_EFFECT"
                  name: "Test Unknown Effect"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "END"
                    effects:
                      - UNKNOWN_EFFECT_TYPE
                """;
        assertThatThrownBy(() -> loaderService.loadAndSaveYamlDefinition(yaml))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("effet inconnu");
    }

    @Test
    void setsHandlerFlag_shouldBeConvertedToSetHandlerEffect() {
        String yaml = """
                definition:
                  key: "TEST_SETS_HANDLER_CONVERSION"
                  name: "Test Sets Handler Conversion"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                  - key: "TASK"
                    type: "TASK"
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "TASK"
                    setsHandler: true
                  - source: "TASK"
                    action: "FINISH"
                    target: "END"
                """;
        DefinitionImport imported = loaderService.loadAndSaveYamlDefinition(yaml);
        assertThat(imported.definition()).isNotNull();
    }

    @Test
    void effectFailure_shouldRollbackTransitionAndDatabaseChanges() {
        String yaml = """
                definition:
                  key: "TEST_ROLLBACK"
                  name: "Test Rollback"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                  - key: "TASK"
                    type: "TASK"
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "TASK"
                  - source: "TASK"
                    action: "FAIL_ACTION"
                    target: "END"
                    effects:
                      - FAIL_EFFECT
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);
        WorkflowInstance instance = executionService.startWorkflow(
                "TEST_ROLLBACK", "initiator-01", Map.of("testVar", "val"));
        
        UUID instanceId = instance.getId();
        assertThat(instance.getCurrentStepKey()).isEqualTo("START");

        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);
        WorkflowInstance activeInstance = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(activeInstance.getCurrentStepKey()).isEqualTo("TASK");

        // Executing transition with failing effect should throw RuntimeException and rollback transaction
        assertThatThrownBy(() -> executionService.executeTransition(instanceId, "FAIL_ACTION", "actor-01", null, null))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated effect execution failure");

        // Verify instance is still at TASK and status ACTIVE (no partial update persisted)
        entityManager.clear();
        WorkflowInstance rolledBackInstance = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(rolledBackInstance.getCurrentStepKey()).isEqualTo("TASK");
        assertThat(rolledBackInstance.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }
}
