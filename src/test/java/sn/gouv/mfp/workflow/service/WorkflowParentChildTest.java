package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;

/**
 * Sprint 6 — Lien dossier parent -> projet enfant (BF-20, BF-25, BF-26).
 * Circuit parent (LETTRE + CREER_ENFANT) et circuit enfant (stations + CLOTURE_PARENT).
 */
@SpringBootTest
@Transactional
class WorkflowParentChildTest {

    @Autowired
    private WorkflowDefinitionLoaderService loaderService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private WorkflowInstanceRepository instanceRepository;

    @Autowired
    private WorkflowHistoryRepository historyRepository;

    @Autowired
    private GeneratedDocumentRepository documentRepository;

    @Autowired
    private EntityManager entityManager;

    // ------------------------------------------------------------------
    // 1. LETTRE cree l'enfant unique et fait passer le parent en LETTRE
    // ------------------------------------------------------------------

    @Test
    void lettre_shouldCreateChildAndSetParentToLettre() {
        loadParentAndChild("PARENT_L1", "CHILD_L1");

        WorkflowInstance parent = executionService.startWorkflow(
                "PARENT_L1", "usager-01", Map.of("testVar", "ctx-parent"));
        UUID parentId = parent.getId();
        executionService.executeTransition(parentId, "SOUMETTRE", "usager-01", null, null);

        executionService.executeTransition(parentId, "LETTRE", "agent-01", "Projet de lettre.", null);

        // Parent en attente de delivrance.
        WorkflowInstance parentAfter = instanceRepository.findById(parentId).orElseThrow();
        assertThat(parentAfter.getStatus()).isEqualTo(InstanceStatus.LETTRE);

        // Un seul projet enfant, rattache au parent et en circuit.
        WorkflowInstance child = instanceRepository.findByParentInstanceId(parentId).orElseThrow();
        assertThat(child.getId()).isNotEqualTo(parentId);
        assertThat(child.getStatus()).isEqualTo(InstanceStatus.EN_CIRCUIT);
        assertThat(child.getCurrentStepKey()).isEqualTo("STATION_1");
        assertThat(child.getParentInstance().getId()).isEqualTo(parentId);

        // Transmission du contexte du parent vers l'enfant.
        assertThat(child.getVariables()).containsEntry("testVar", "ctx-parent");
        assertThat(child.getInitiatorId()).isEqualTo("usager-01");

        // Historiques : INITIATION de l'enfant + traitement LETTRE du parent.
        var childTrail = historyRepository.findByInstanceIdOrderByTimestampAsc(child.getId());
        assertThat(childTrail).hasSize(1);
        assertThat(childTrail.get(0).getAction()).isEqualTo("INITIATION");
        var parentTrail = historyRepository.findByInstanceIdOrderByTimestampAsc(parentId);
        assertThat(parentTrail)
                .anySatisfy(h -> {
                    assertThat(h.getAction()).isEqualTo("LETTRE");
                    assertThat(h.getTreatmentType()).isEqualTo("LETTRE");
                });
    }

    // ------------------------------------------------------------------
    // 2. Deuxieme projet enfant refuse (exception explicite)
    // ------------------------------------------------------------------

    @Test
    void secondChildOnSameParent_shouldBeRejected() {
        loadParentAndChild("PARENT_L2", "CHILD_L2");

        WorkflowInstance parent = executionService.startWorkflow(
                "PARENT_L2", "usager-01", Map.of("testVar", "val"));
        UUID parentId = parent.getId();
        executionService.executeTransition(parentId, "SOUMETTRE", "usager-01", null, null);
        executionService.executeTransition(parentId, "LETTRE", "agent-01", null, null);
        assertThat(instanceRepository.findByParentInstanceId(parentId)).isPresent();

        // Le parent est fige en LETTRE : on le reactive (et ramene a l'etape de depart)
        // pour isoler la protection de l'effet CREER_ENFANT elle-meme.
        WorkflowInstance reactivated = instanceRepository.findById(parentId).orElseThrow();
        reactivated.setStatus(InstanceStatus.ACTIVE);
        reactivated.setCurrentStepKey("INSTRUCTION");
        instanceRepository.save(reactivated);

        assertThatThrownBy(() ->
                executionService.executeTransition(parentId, "LETTRE", "agent-01", null, null))
                .isInstanceOf(WorkflowConflictException.class)
                .hasMessageContaining("possède déjà un projet enfant");

        // Toujours un seul enfant.
        assertThat(instanceRepository.findByParentInstanceId(parentId)).isPresent();
    }

    // ------------------------------------------------------------------
    // 3. Avancement du projet enfant a travers ses stations
    // ------------------------------------------------------------------

    @Test
    void child_shouldAdvanceThroughStations() {
        loadParentAndChild("PARENT_L3", "CHILD_L3");

        WorkflowInstance parent = executionService.startWorkflow(
                "PARENT_L3", "usager-01", Map.of("testVar", "val"));
        UUID parentId = parent.getId();
        executionService.executeTransition(parentId, "SOUMETTRE", "usager-01", null, null);
        executionService.executeTransition(parentId, "LETTRE", "agent-01", null, null);
        WorkflowInstance child = instanceRepository.findByParentInstanceId(parentId).orElseThrow();
        UUID childId = child.getId();

        // STATION_1 -> STATION_2 : le projet avance malgre le parent fige en LETTRE.
        WorkflowInstance afterFirst = executionService.executeTransition(
                childId, "VALIDER", "agent-bureau", null, null);
        assertThat(afterFirst.getCurrentStepKey()).isEqualTo("STATION_2");
        assertThat(afterFirst.getStatus()).isEqualTo(InstanceStatus.EN_CIRCUIT);

        // Le parent reste intact pendant l'instruction du projet.
        WorkflowInstance parentStill = instanceRepository.findById(parentId).orElseThrow();
        assertThat(parentStill.getStatus()).isEqualTo(InstanceStatus.LETTRE);
    }

    // ------------------------------------------------------------------
    // 4. Delivrance finale : projet DELIVRE + parent CLOTURE, meme transaction
    // ------------------------------------------------------------------

    @Test
    void finalDelivery_shouldDeliverChildAndCloseParentAtomically() {
        loadParentAndChild("PARENT_L4", "CHILD_L4");

        WorkflowInstance parent = executionService.startWorkflow(
                "PARENT_L4", "usager-01", Map.of("testVar", "val"));
        UUID parentId = parent.getId();
        executionService.executeTransition(parentId, "SOUMETTRE", "usager-01", null, null);
        executionService.executeTransition(parentId, "LETTRE", "agent-01", null, null);
        UUID childId = instanceRepository.findByParentInstanceId(parentId).orElseThrow().getId();

        executionService.executeTransition(childId, "VALIDER", "agent-bureau", null, null);

        // Delivrance : GENERATE_DOCUMENT (la lettre) puis CLOTURE_PARENT, meme transaction.
        executionService.executeTransition(childId, "DELIVRER", "agent-bureau", null, null);

        WorkflowInstance childAfter = instanceRepository.findById(childId).orElseThrow();
        assertThat(childAfter.getStatus()).isEqualTo(InstanceStatus.DELIVRE);
        assertThat(childAfter.getCurrentStepKey()).isEqualTo("STATION_FINALE");

        WorkflowInstance parentAfter = instanceRepository.findById(parentId).orElseThrow();
        assertThat(parentAfter.getStatus()).isEqualTo(InstanceStatus.CLOTURE);

        // La lettre (document du projet) est emise dans la transaction.
        assertThat(documentRepository.findByInstanceId(childId)).isPresent();

        // Trace d'audit de la cloture sur le parent.
        var parentTrail = historyRepository.findByInstanceIdOrderByTimestampAsc(parentId);
        assertThat(parentTrail).anySatisfy(h -> assertThat(h.getAction()).isEqualTo("CLOTURE"));

        // Aucun residu de variable reservee sur l'enfant.
        assertThat(childAfter.getVariables()).doesNotContainKeys("_treatmentType", "_rejectionReasonCode");
    }

    // ------------------------------------------------------------------
    // 5. Echec pendant la delivrance : transaction annulee
    // ------------------------------------------------------------------

    @Test
    void failedDeliveryEffect_shouldRollbackChildAndParent() {
        loadParentAndChildFailing("PARENT_L5", "CHILD_L5");

        WorkflowInstance parent = executionService.startWorkflow(
                "PARENT_L5", "usager-01", Map.of("testVar", "val"));
        UUID parentId = parent.getId();
        executionService.executeTransition(parentId, "SOUMETTRE", "usager-01", null, null);
        executionService.executeTransition(parentId, "LETTRE", "agent-01", null, null);
        UUID childId = instanceRepository.findByParentInstanceId(parentId).orElseThrow().getId();

        executionService.executeTransition(childId, "VALIDER", "agent-bureau", null, null);

        // Echec simule apres CLOTURE_PARENT : toute la transaction est annulee.
        assertThatThrownBy(() ->
                executionService.executeTransition(childId, "DELIVRER", "agent-bureau", null, null))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated effect execution failure");

        entityManager.clear();

        // Projet non delivre.
        WorkflowInstance childAfter = instanceRepository.findById(childId).orElseThrow();
        assertThat(childAfter.getStatus()).isNotEqualTo(InstanceStatus.DELIVRE);

        // Parent non cloture.
        WorkflowInstance parentAfter = instanceRepository.findById(parentId).orElseThrow();
        assertThat(parentAfter.getStatus()).isNotEqualTo(InstanceStatus.CLOTURE);
        assertThat(parentAfter.getStatus()).isEqualTo(InstanceStatus.LETTRE);

        // Aucun document emis.
        assertThat(documentRepository.findByInstanceId(childId)).isEmpty();
    }

    // ------------------------------------------------------------------
    // Helpers : circuits parent/enfant
    // ------------------------------------------------------------------

    /** Circuit parent dont l'action LETTRE cree le projet enfant. */
    private void loadParentAndChild(String parentKey, String childKey) {
        loadParentCircuit(parentKey, childKey);
        loaderService.loadAndSaveYamlDefinition(childYaml(childKey, false));
    }

    /** Comme {@link #loadParentAndChild} mais la delivrance echoue (FAIL_EFFECT). */
    private void loadParentAndChildFailing(String parentKey, String childKey) {
        loadParentCircuit(parentKey, childKey);
        loaderService.loadAndSaveYamlDefinition(childYaml(childKey, true));
    }

    private void loadParentCircuit(String parentKey, String childKey) {
        loaderService.loadAndSaveYamlDefinition("""
                definition:
                  key: "%s"
                  name: "Parent %s"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "START"
                    type: "START"
                    owners: ["USAGER"]
                  - key: "INSTRUCTION"
                    type: "TASK"
                    owners: ["AGENT_INSTRUCTION"]
                  - key: "END"
                    type: "END"
                    owners: ["AGENT_INSTRUCTION"]
                transitions:
                  - source: "START"
                    action: "SOUMETTRE"
                    target: "INSTRUCTION"
                  - source: "INSTRUCTION"
                    action: "LETTRE"
                    target: "INSTRUCTION"
                    effects:
                      - type: CREER_ENFANT
                        params:
                          workflowKey: "%s"
                  - source: "INSTRUCTION"
                    action: "VALIDER"
                    target: "END"
                """.formatted(parentKey, parentKey, childKey));
    }

    /** Circuit enfant : deux stations puis delivrance (CLOTURE_PARENT [+ FAIL_EFFECT]). */
    private static String childYaml(String key, boolean failingDelivery) {
        String deliveryEffects = failingDelivery
                ? "                      - CLOTURE_PARENT\n                      - FAIL_EFFECT"
                : "                      - GENERATE_DOCUMENT\n                      - CLOTURE_PARENT";
        return """
                definition:
                  key: "%s"
                  name: "Projet %s"
                variables:
                  - key: "testVar"
                    type: "string"
                steps:
                  - key: "STATION_1"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "STATION_2"
                    type: "TASK"
                    owners: ["AGENT_BUREAU"]
                  - key: "STATION_FINALE"
                    type: "END"
                    owners: ["AGENT_BUREAU"]
                transitions:
                  - source: "STATION_1"
                    action: "VALIDER"
                    target: "STATION_2"
                  - source: "STATION_2"
                    action: "DELIVRER"
                    target: "STATION_FINALE"
                    effects:
                %s
                """.formatted(key, key, deliveryEffects);
    }
}
