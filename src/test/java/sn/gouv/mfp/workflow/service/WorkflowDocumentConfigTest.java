package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.dto.DefinitionImport;

@SpringBootTest
@Transactional
class WorkflowDocumentConfigTest {

    @Autowired
    private WorkflowDefinitionLoaderService loaderService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private WorkflowInstanceRepository instanceRepository;

    @Autowired
    private WorkflowDefinitionRepository definitionRepository;

    @Test
    void yamlWithDocumentBlock_shouldDeserializeAndPersist() {
        String yaml = """
                definition:
                  key: "DOC_TEST"
                  name: "Test Document Config"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  templateId: "00000000-0000-0000-0000-000000000001"
                  numberPattern: "DOC-{YYYY}-{DIRECTION}-{SEQ:4}"
                  numberScope: "DGFP"
                  fieldMapping:
                    numero: "system:number"
                    date: "system:date"
                  stamp:
                    enabled: false
                    position: "bottom-right"
                steps:
                  - key: "START"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "NUMEROTEUR"
                    type: "TASK"
                    owners: ["NUMEROTEUR"]
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "NUMEROTEUR"
                  - source: "NUMEROTEUR"
                    action: "VALIDER"
                    target: "END"
                    effects:
                      - SET_HANDLER
                      - ASSIGN_NUMBER
                      - GENERATE_DOCUMENT
                """;
        DefinitionImport imported = loaderService.loadAndSaveYamlDefinition(yaml);
        assertThat(imported.definition()).isNotNull();
        assertThat(imported.definition().getDocumentConfig()).isNotNull();
        assertThat(imported.definition().getDocumentConfig().get("numberPattern"))
                .isEqualTo("DOC-{YYYY}-{DIRECTION}-{SEQ:4}");
        assertThat(imported.definition().getDocumentConfig().get("numberScope")).isEqualTo("DGFP");
    }

    @Test
    void yamlWithoutDocumentBlock_shouldRemainCompatible() {
        String yaml = """
                definition:
                  key: "NO_DOC_TEST"
                  name: "No Document"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "END"
                """;
        DefinitionImport imported = loaderService.loadAndSaveYamlDefinition(yaml);
        assertThat(imported.definition()).isNotNull();
        assertThat(imported.definition().getDocumentConfig()).isNull();
    }

    @Test
    void assignNumber_shouldGenerateUniqueNumberWithoutManualSaisie() {
        String yaml = """
                definition:
                  key: "NUMEROTAGE_TEST"
                  name: "Test Numérotation"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberPattern: "DOC-{YYYY}-{DIRECTION}-{SEQ:4}"
                  numberScope: "TEST_SCOPE"
                steps:
                  - key: "START"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "NUMEROTEUR"
                    type: "TASK"
                    owners: ["NUMEROTEUR"]
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "NUMEROTEUR"
                  - source: "NUMEROTEUR"
                    action: "VALIDER"
                    target: "END"
                    effects:
                      - SET_HANDLER
                      - ASSIGN_NUMBER
                      - GENERATE_DOCUMENT
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "NUMEROTAGE_TEST", "initiator-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();

        // Passer NUMEROTEUR puis VALIDER : ASSIGN_NUMBER génère automatiquement le numéro
        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);
        executionService.executeTransition(instanceId, "VALIDER", "actor-01", null, null);
        WorkflowInstance afterFirst = instanceRepository.findById(instanceId).orElseThrow();
        assertThat((String) afterFirst.getVariables().get("numeroOfficiel"))
                .isNotNull()
                .matches("DOC-\\d{4}-TESTSCOPE-\\d{4}");

        // Une seconde instance doit obtenir un numéro différent (incrémentation atomique)
        WorkflowInstance instance2 = executionService.startWorkflow(
                "NUMEROTAGE_TEST", "initiator-02", Map.of("testVar", "val2"));
        UUID instanceId2 = instance2.getId();
        executionService.executeTransition(instanceId2, "GO", "actor-01", null, null);
        executionService.executeTransition(instanceId2, "VALIDER", "actor-01", null, null);
        WorkflowInstance afterSecond = instanceRepository.findById(instanceId2).orElseThrow();
        assertThat((String) afterSecond.getVariables().get("numeroOfficiel"))
                .isNotNull()
                .matches("DOC-\\d{4}-TESTSCOPE-\\d{4}")
                .isNotEqualTo((String) afterFirst.getVariables().get("numeroOfficiel"));
    }

    @Test
    void assignNumber_withoutDocumentBlock_shouldUseDefaultPattern() {
        String yaml = """
                definition:
                  key: "DEFAULT_NUM_TEST"
                  name: "Default Number"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "NUMEROTEUR"
                    type: "TASK"
                    owners: ["NUMEROTEUR"]
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "NUMEROTEUR"
                  - source: "NUMEROTEUR"
                    action: "VALIDER"
                    target: "END"
                    effects:
                      - ASSIGN_NUMBER
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "DEFAULT_NUM_TEST", "initiator-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        // Passer NUMEROTEUR puis VALIDER : ASSIGN_NUMBER génère automatiquement le numéro
        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);
        executionService.executeTransition(instanceId, "VALIDER", "actor-01", null, null);
        WorkflowInstance after = instanceRepository.findById(instanceId).orElseThrow();
        assertThat((String) after.getVariables().get("numeroOfficiel"))
                .isNotNull()
                .matches("ACT-\\d{4}-[A-Z0-9]+-\\d{4}");
    }

    @Test
    void definitionWithDocumentBlock_shouldPersistInDatabase() {
        String yaml = """
                definition:
                  key: "PERSIST_DOC_TEST"
                  name: "Persist Doc"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberScope: "PERSIST_SCOPE"
                steps:
                  - key: "START"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "END"
                    type: "END"
                transitions:
                  - source: "START"
                    action: "GO"
                    target: "END"
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        var def = definitionRepository.findByKey("PERSIST_DOC_TEST").stream()
                .findFirst().orElseThrow();
        assertThat(def.getDocumentConfig()).isNotNull();
        assertThat(def.getDocumentConfig().get("numberScope")).isEqualTo("PERSIST_SCOPE");
    }
}
