package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;

@SpringBootTest
@Transactional
class WorkflowStampTest {

    @Autowired
    private WorkflowDefinitionLoaderService loaderService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private WorkflowInstanceRepository instanceRepository;

    @Autowired
    private GeneratedDocumentRepository documentRepository;

    @Autowired
    private WorkflowDefinitionRepository definitionRepository;

    @Test
    void yamlWithStampBlock_shouldPersistStampConfig() {
        String yaml = """
                definition:
                  key: "STAMP_PERSIST_TEST"
                  name: "Stamp Persist"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberScope: "STAMPSCOPE"
                  stamp:
                    enabled: true
                    imageKey: "stamp-test.png"
                    position: "bottom-right"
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

        var def = definitionRepository.findByKey("STAMP_PERSIST_TEST").stream()
                .findFirst().orElseThrow();
        assertThat(def.getDocumentConfig()).isNotNull();
        assertThat(def.getDocumentConfig().get("stamp")).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> stamp = (Map<String, Object>) def.getDocumentConfig().get("stamp");
        assertThat(stamp.get("enabled")).isEqualTo(true);
        assertThat(stamp.get("imageKey")).isEqualTo("stamp-test.png");
        assertThat(stamp.get("position")).isEqualTo("bottom-right");
    }

    @Test
    void generateDocument_withStampEnabled_shouldProduceStampedDocument() {
        String yaml = """
                definition:
                  key: "STAMP_ENABLED_TEST"
                  name: "Stamp Enabled"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberScope: "STAMPON"
                  stamp:
                    enabled: true
                    position: "bottom-right"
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
                    effects:
                      - GENERATE_DOCUMENT
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "STAMP_ENABLED_TEST", "initiator-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);

        WorkflowInstance after = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(after.getStatus().name()).isEqualTo("COMPLETED");

        GeneratedDocument doc = documentRepository.findByInstanceId(instanceId).orElseThrow();
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);
    }

    @Test
    void generateDocument_withStampDisabled_shouldProducePlainDocument() {
        String yaml = """
                definition:
                  key: "STAMP_DISABLED_TEST"
                  name: "Stamp Disabled"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberScope: "STAMPOFF"
                  stamp:
                    enabled: false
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
                    effects:
                      - GENERATE_DOCUMENT
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "STAMP_DISABLED_TEST", "initiator-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);

        GeneratedDocument doc = documentRepository.findByInstanceId(instanceId).orElseThrow();
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);
    }

    @Test
    void generateDocument_withImageStamp_shouldApplyImage() {
        String yaml = """
                definition:
                  key: "STAMP_IMAGE_TEST"
                  name: "Stamp Image"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberScope: "STAMPIMG"
                  stamp:
                    enabled: true
                    imageKey: "stamp-test.png"
                    position: "bottom-left"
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
                    effects:
                      - GENERATE_DOCUMENT
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "STAMP_IMAGE_TEST", "initiator-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);

        GeneratedDocument doc = documentRepository.findByInstanceId(instanceId).orElseThrow();
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);
    }

    @Test
    void generateDocument_withoutStampBlock_shouldProducePlainDocument() {
        String yaml = """
                definition:
                  key: "NO_STAMP_BLOCK_TEST"
                  name: "No Stamp Block"
                variables:
                  - key: "testVar"
                    type: "string"
                document:
                  numberScope: "NOSTAMP"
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
                    effects:
                      - GENERATE_DOCUMENT
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "NO_STAMP_BLOCK_TEST", "initiator-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "GO", "actor-01", null, null);

        GeneratedDocument doc = documentRepository.findByInstanceId(instanceId).orElseThrow();
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);
    }
}
