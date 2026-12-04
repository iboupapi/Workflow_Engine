package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.definition.MotifRejet;
import sn.gouv.mfp.workflow.domain.definition.MotifRejetPortee;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowForbiddenException;
import sn.gouv.mfp.workflow.repository.MotifRejetRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.effect.RecordRejectEffectExecutor;

@SpringBootTest
@Transactional
class WorkflowTreatmentsTest {

    @Autowired
    private WorkflowDefinitionLoaderService loaderService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private WorkflowInstanceRepository instanceRepository;

    @Autowired
    private WorkflowHistoryRepository historyRepository;

    @Autowired
    private MotifRejetRepository motifRepository;

    // ---------------------------------------------------------------------
    // 1. Prise en charge : transition par un agent habilité (contrôle de rôle)
    // ---------------------------------------------------------------------

    @Test
    void takeInCharge_byAuthorizedAgent_shouldMoveToProcessingStep() {
        String yaml = """
                definition:
                  key: "TAKE_CHARGE_TEST"
                  name: "Test Prise en Charge"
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
                    action: "PRENDRE_EN_CHARGE"
                    target: "INSTRUCTION"
                    setsHandler: true
                  - source: "INSTRUCTION"
                    action: "VALIDER"
                    target: "END"
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "TAKE_CHARGE_TEST", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();

        // Soumission par l'usager (chemin de confiance, rôle non contrôlé au START).
        executionService.executeTransition(instanceId, "SOUMETTRE", "usager-01", null, null);

        // Prise en charge par un agent habilité (rôle AGENT_INSTRUCTION sur INSTRUCTION).
        WorkflowInstance taken = executionService.executeTransition(
                instanceId, "PRENDRE_EN_CHARGE", "agent-01", null, null,
                Set.of("AGENT_INSTRUCTION"), null, null);
        assertThat(taken.getCurrentStepKey()).isEqualTo("INSTRUCTION");
        assertThat(taken.getHandlerActorId()).isEqualTo("agent-01");

        // L'historique enregistre la prise en charge.
        var trail = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        assertThat(trail).hasSize(3); // INITIATION + SOUMETTRE + PRENDRE_EN_CHARGE
        assertThat(trail.get(2).getAction()).isEqualTo("PRENDRE_EN_CHARGE");
        assertThat(trail.get(2).getActorId()).isEqualTo("agent-01");
    }

    @Test
    void takeInCharge_byUnauthorizedRole_shouldBeRefused() {
        String yaml = """
                definition:
                  key: "TAKE_CHARGE_FORBIDDEN"
                  name: "Test Prise en Charge Refus"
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
                    action: "VALIDER"
                    target: "END"
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "TAKE_CHARGE_FORBIDDEN", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "SOUMETTRE", "usager-01", null, null);

        // Rôle non responsable de l'étape INSTRUCTION : refus (403).
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                executionService.executeTransition(
                        instanceId, "VALIDER", "agent-02", null, null,
                        Set.of("AUTRE_ROLE"), null, null))
                .isInstanceOf(WorkflowForbiddenException.class);
    }

    // ---------------------------------------------------------------------
    // 2. REJET avec motif sélectionné dans motifs_rejet
    // ---------------------------------------------------------------------

    @Test
    void reject_withSelectedMotif_shouldRecordTreatmentInHistory() {
        // Motif administrable.
        MotifRejet motif = new MotifRejet();
        motif.setCode("PIECE_MANQUANTE");
        motif.setLibelle("Pièce jointe manquante");
        motif.setPortee(MotifRejetPortee.TOUS);
        motifRepository.save(motif);

        String yaml = eserviceYamlWithReject("REJECT_MOTIF_TEST");
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "REJECT_MOTIF_TEST", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "SOUMETTRE", "agent-01", null, null);

        // REJET avec motif sélectionné (code) + observation.
        Map<String, Object> vars = new HashMap<>();
        vars.put(RecordRejectEffectExecutor.REJECTION_REASON_VARIABLE, "PIECE_MANQUANTE");
        executionService.executeTransition(
                instanceId, "REJETER", "agent-01",
                "Le demandeur n'a pas fourni l'attestation.", vars);

        var trail = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        var rejectEntry = trail.stream()
                .filter(h -> "REJETER".equals(h.getAction()))
                .findFirst().orElseThrow();

        assertThat(rejectEntry.getTreatmentType()).isEqualTo("REJET");
        assertThat(rejectEntry.getObservation())
                .isEqualTo("Le demandeur n'a pas fourni l'attestation.");
        assertThat(rejectEntry.getRejectionReasonCode()).isEqualTo("PIECE_MANQUANTE");
        assertThat(rejectEntry.getComment())
                .isEqualTo("Le demandeur n'a pas fourni l'attestation.");
    }

    // ---------------------------------------------------------------------
    // 3. REJET avec motif "Autre" (texte libre, pas de code)
    // ---------------------------------------------------------------------

    @Test
    void reject_withAutreMotif_shouldRecordFreeTextObservation() {
        String yaml = eserviceYamlWithReject("REJECT_AUTRE_TEST");
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "REJECT_AUTRE_TEST", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "SOUMETTRE", "agent-01", null, null);

        // REJET avec motif "Autre" : observation en texte libre, aucun code.
        executionService.executeTransition(
                instanceId, "REJETER", "agent-01",
                "Motif libre : dossier incomplet sur plusieurs points.", null);

        var trail = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        var rejectEntry = trail.stream()
                .filter(h -> "REJETER".equals(h.getAction()))
                .findFirst().orElseThrow();

        assertThat(rejectEntry.getTreatmentType()).isEqualTo("REJET");
        assertThat(rejectEntry.getObservation())
                .isEqualTo("Motif libre : dossier incomplet sur plusieurs points.");
        assertThat(rejectEntry.getRejectionReasonCode()).isNull();
    }

    // ---------------------------------------------------------------------
    // 4. Commission : historisation du type de traitement
    // ---------------------------------------------------------------------

    @Test
    void commission_shouldRecordTreatmentTypeInHistory() {
        String yaml = """
                definition:
                  key: "COMMISSION_TEST"
                  name: "Test Commission"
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
                  - key: "COMMISSION"
                    type: "TASK"
                    owners: ["MEMBRE_COMMISSION"]
                  - key: "END"
                    type: "END"
                    owners: ["AGENT_INSTRUCTION"]
                transitions:
                  - source: "START"
                    action: "SOUMETTRE"
                    target: "INSTRUCTION"
                  - source: "INSTRUCTION"
                    action: "COMMISSION"
                    target: "COMMISSION"
                    effects:
                      - RECORD_COMMISSION
                  - source: "COMMISSION"
                    action: "AVIS"
                    target: "INSTRUCTION"
                  - source: "INSTRUCTION"
                    action: "VALIDER"
                    target: "END"
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "COMMISSION_TEST", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "SOUMETTRE", "agent-01", null, null);

        executionService.executeTransition(
                instanceId, "COMMISSION", "agent-01",
                "Saisine de la commission d'examen.", null);

        var trail = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        var commissionEntry = trail.stream()
                .filter(h -> "COMMISSION".equals(h.getAction()))
                .findFirst().orElseThrow();

        assertThat(commissionEntry.getTreatmentType()).isEqualTo("COMMISSION");
        assertThat(commissionEntry.getObservation())
                .isEqualTo("Saisine de la commission d'examen.");
        assertThat(commissionEntry.getRejectionReasonCode()).isNull();
    }

    // ---------------------------------------------------------------------
    // 4bis. LETTRE : historisation par détection du nom d'action
    // ---------------------------------------------------------------------

    @Test
    void lettre_shouldRecordTreatmentTypeInHistory() {
        String yaml = """
                definition:
                  key: "LETTRE_TEST"
                  name: "Test Lettre"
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
                  - key: "REDACTION"
                    type: "TASK"
                    owners: ["REDACTEUR"]
                  - key: "END"
                    type: "END"
                    owners: ["REDACTEUR"]
                transitions:
                  - source: "START"
                    action: "SOUMETTRE"
                    target: "INSTRUCTION"
                  - source: "INSTRUCTION"
                    action: "LETTRE"
                    target: "REDACTION"
                  - source: "REDACTION"
                    action: "VALIDER"
                    target: "END"
                """;
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "LETTRE_TEST", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "SOUMETTRE", "agent-01", null, null);

        executionService.executeTransition(
                instanceId, "LETTRE", "agent-01",
                "Projet de lettre à rédiger.", null);

        var trail = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        var lettreEntry = trail.stream()
                .filter(h -> "LETTRE".equals(h.getAction()))
                .findFirst().orElseThrow();

        assertThat(lettreEntry.getTreatmentType()).isEqualTo("LETTRE");
        assertThat(lettreEntry.getObservation()).isEqualTo("Projet de lettre à rédiger.");
    }

    // ---------------------------------------------------------------------
    // 5. Variables réservées consommées (pas exposées comme variables métier)
    // ---------------------------------------------------------------------

    @Test
    void reservedVariables_shouldBeConsumedAfterTransition() {
        String yaml = eserviceYamlWithReject("REJECT_CLEANUP_TEST");
        loaderService.loadAndSaveYamlDefinition(yaml);

        WorkflowInstance instance = executionService.startWorkflow(
                "REJECT_CLEANUP_TEST", "usager-01", Map.of("testVar", "val"));
        UUID instanceId = instance.getId();
        executionService.executeTransition(instanceId, "SOUMETTRE", "agent-01", null, null);

        Map<String, Object> vars = new HashMap<>();
        vars.put(RecordRejectEffectExecutor.REJECTION_REASON_VARIABLE, "PIECE_MANQUANTE");
        executionService.executeTransition(
                instanceId, "REJETER", "agent-01", "Observation test.", vars);

        WorkflowInstance after = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(after.getVariables())
                .doesNotContainKey(RecordRejectEffectExecutor.TREATMENT_TYPE_VARIABLE)
                .doesNotContainKey(RecordRejectEffectExecutor.REJECTION_REASON_VARIABLE);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private static String eserviceYamlWithReject(String key) {
        return """
                definition:
                  key: "%s"
                  name: "Test Rejet Motif"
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
                    setsHandler: true
                  - source: "INSTRUCTION"
                    action: "REJETER"
                    target: "RESPONSABLE_TRAITEMENT"
                    effects:
                      - RECORD_REJECT
                    ui:
                      comment:
                        required: true
                  - source: "INSTRUCTION"
                    action: "VALIDER"
                    target: "END"
                """.formatted(key);
    }
}
