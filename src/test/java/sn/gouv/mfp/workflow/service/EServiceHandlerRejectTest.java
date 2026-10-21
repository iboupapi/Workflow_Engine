package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StreamUtils;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.MissingRequiredDataException;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;
import sn.gouv.mfp.workflow.repository.WorkflowTransitionRepository;

/**
 * Phase 1 — clôture de l'écart E-Service. Règle métier (rapport d'étude) : le rejet des autorités
 * supérieures (DLEC/DGFP) revient à la <strong>personne responsable du traitement initial</strong> —
 * l'agent traitant si la demande lui a été imputée, le chef de division s'il a traité lui-même.
 * <p>
 * Exigence MOT-06 : la cible {@code RESPONSABLE_TRAITEMENT} s'appuie sur le marqueur
 * {@code setsHandler} porté par la <strong>transition de traitement</strong>. Le traitement direct
 * (chef) et le traitement délégué (agent) sont deux transitions distinctes ; seule la validation
 * après délégation n'est pas marquée, pour ne pas écraser le marqueur de l'agent.
 */
@SpringBootTest
@Transactional
class EServiceHandlerRejectTest {

    @Autowired
    private WorkflowDefinitionLoaderService loaderService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private WorkflowStepRepository steps;

    @Autowired
    private WorkflowTransitionRepository transitions;

    @Autowired
    private WorkflowInstanceRepository instances;

    @Autowired
    private WorkflowHistoryRepository histories;

    @Test
    void setsHandlerMarker_shouldBeCarriedByTreatmentTransitions() throws Exception {
        WorkflowDefinition definition = loadUnique();

        assertThat(setsHandlerTransitions(definition))
                .containsExactlyInAnyOrder(
                        "AGENT_TRAITEMENT|VALIDER|CHEF_DIVISION", // traitement délégué
                        "CHEF_DIVISION|VALIDER|DLEC");                // traitement direct
    }

    @Test
    void directTreatment_rejectAtDlec_shouldReturnToChefDivision() throws Exception {
        String key = loadUniqueKey();
        loaderService.loadAndSaveYamlDefinition(eserviceYamlAs(key));

        WorkflowInstance instance = executionService.startWorkflow(
                key, "citoyen-01", null, "DEPOT_CITOYEN");
        executionService.executeTransition(instance.getId(), "SOUMETTRE", "citoyen-01", null, null);
        assertAt(instance.getId(), "CHEF_DIVISION");

        // Traitement DIRECT : le chef valide lui-même vers la DLEC.
        executionService.executeTransition(
                instance.getId(), "VALIDER", "chef-division-01", "Validé en direct", null);
        assertAt(instance.getId(), "DLEC");

        WorkflowInstance rejected = executionService.executeTransition(
                instance.getId(), "REJETER", "dlec-01", "Dossier incomplet", null);

        assertThat(rejected.getCurrentStepKey()).isEqualTo("CHEF_DIVISION");
        assertThat(rejected.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }

    @Test
    void delegatedTreatment_rejectAtDlec_shouldReturnToAgentTraitement() throws Exception {
        String key = loadUniqueKey();
        loaderService.loadAndSaveYamlDefinition(eserviceYamlAs(key));

        WorkflowInstance instance = executionService.startWorkflow(
                key, "citoyen-01", null, "DEPOT_CITOYEN");
        executionService.executeTransition(instance.getId(), "SOUMETTRE", "citoyen-01", null, null);

        // Traitement DÉLÉGUÉ : le chef impute à un agent, qui traite et transmet (marqueur = agent).
        executionService.executeTransition(instance.getId(), "IMPUTER", "chef-division-01", null,
                Map.of("assignee", "agent-traitement-01"));
        executionService.executeTransition(
                instance.getId(), "VALIDER", "agent-traitement-01", null, null);
        assertAt(instance.getId(), "CHEF_DIVISION");

        // Validation après délégation : le chef transmet sans se marquer (marqueur = agent conservé).
        executionService.executeTransition(
                instance.getId(), "VALIDER", "chef-division-01", null, null);
        assertAt(instance.getId(), "DLEC");

        WorkflowInstance rejected = executionService.executeTransition(
                instance.getId(), "REJETER", "dlec-01", "Dossier incomplet", null);

        assertThat(rejected.getCurrentStepKey()).isEqualTo("AGENT_TRAITEMENT");
        assertThat(rejected.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }

    @Test
    void rejectUsager_withoutReason_shouldBeRefusedByTheConfiguredAction() throws Exception {
        String key = loadUniqueKey();
        loaderService.loadAndSaveYamlDefinition(eserviceYamlAs(key));

        WorkflowInstance instance = executionService.startWorkflow(
                key, "citoyen-01", null, "DEPOT_CITOYEN");
        executionService.executeTransition(instance.getId(), "SOUMETTRE", "citoyen-01", null, null);
        executionService.executeTransition(
                instance.getId(), "VALIDER", "chef-division-01", null, null);

        // Le YAML déclare 'ui.comment.required' sur REJET_USAGER : un appel direct de l'API
        // ne peut pas contourner la règle de la console.
        assertThatThrownBy(() -> executionService.executeTransition(
                instance.getId(), "REJET_USAGER", "dlec-01", null, null))
                .isInstanceOf(MissingRequiredDataException.class)
                .hasMessageContaining("Motif obligatoire");

        assertAt(instance.getId(), "DLEC");
    }

    @Test
    void rejectUsager_shouldReturnToTheDepositAndKeepTheFileActive() throws Exception {
        String key = loadUniqueKey();
        loaderService.loadAndSaveYamlDefinition(eserviceYamlAs(key));

        WorkflowInstance instance = executionService.startWorkflow(
                key, "citoyen-01", null, "DEPOT_CITOYEN");
        executionService.executeTransition(instance.getId(), "SOUMETTRE", "citoyen-01", null, null);
        executionService.executeTransition(
                instance.getId(), "VALIDER", "chef-division-01", null, null);
        assertAt(instance.getId(), "DLEC");

        // FRM-04 : la DLEC ne rejette pas vers le traitement, elle demande une correction
        // au citoyen. Pas de statut dédié : le dossier reste ACTIVE, prêt à être resoumis.
        WorkflowInstance corrected = executionService.executeTransition(
                instance.getId(), "REJET_USAGER", "dlec-01", "Pièce d'identité illisible", null);

        assertThat(corrected.getCurrentStepKey()).isEqualTo("DEPOT_CITOYEN");
        assertThat(corrected.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
        assertThat(historyOf(instance.getId()))
                .filteredOn(h -> "REJET_USAGER".equals(h.getAction()))
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.getFromStep()).isEqualTo("DLEC");
                    assertThat(h.getToStep()).isEqualTo("DEPOT_CITOYEN");
                    assertThat(h.getComment()).isEqualTo("Pièce d'identité illisible");
                });

        // Resoumission : même transition SOUMETTRE, le circuit repart de la première instruction.
        WorkflowInstance resubmitted = executionService.executeTransition(
                instance.getId(), "SOUMETTRE", "citoyen-01", null, null);
        assertThat(resubmitted.getCurrentStepKey()).isEqualTo("CHEF_DIVISION");
        assertThat(resubmitted.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }

    @Test
    void rejectAtSg_shouldReturnToTheTreatmentOfficer() throws Exception {
        String key = loadUniqueKey();
        loaderService.loadAndSaveYamlDefinition(eserviceYamlAs(key));

        WorkflowInstance instance = executionService.startWorkflow(
                key, "citoyen-01", null, "DEPOT_CITOYEN");
        executionService.executeTransition(instance.getId(), "SOUMETTRE", "citoyen-01", null, null);
        // Traitement DIRECT, puis validation par la DLEC et la DGFP jusqu'au SG.
        executionService.executeTransition(
                instance.getId(), "VALIDER", "chef-division-01", null, null);
        executionService.executeTransition(instance.getId(), "VALIDER", "dlec-01", null, null);
        executionService.executeTransition(instance.getId(), "VALIDER", "dgfp-01", null, null);
        assertAt(instance.getId(), "SG");

        WorkflowInstance rejected = executionService.executeTransition(
                instance.getId(), "REJETER", "sg-01", "Refusé par le SG", null);

        assertThat(rejected.getCurrentStepKey()).isEqualTo("CHEF_DIVISION");
        assertThat(rejected.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }

    private List<String> setsHandlerTransitions(WorkflowDefinition definition) {
        List<String> marked = new ArrayList<>();
        for (WorkflowStep step : steps.findByDefinitionId(definition.getId())) {
            for (WorkflowTransition transition : transitions.findBySourceStepId(step.getId())) {
                if (transition.isSetsHandler()) {
                    marked.add(step.getStepKey() + "|" + transition.getAction()
                            + "|" + transition.getTargetStepKey());
                }
            }
        }
        return marked;
    }

    private WorkflowDefinition loadUnique() throws Exception {
        String key = loadUniqueKey();
        return loaderService.loadAndSaveYamlDefinition(eserviceYamlAs(key)).definition();
    }

    private String loadUniqueKey() {
        return "ESERVICE_HR_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private void assertAt(UUID instanceId, String expectedStep) {
        assertThat(instances.findById(instanceId).orElseThrow().getCurrentStepKey())
                .isEqualTo(expectedStep);
    }

    private List<WorkflowHistory> historyOf(UUID instanceId) {
        return histories.findByInstanceIdOrderByTimestampAsc(instanceId);
    }

    private String eserviceYamlAs(String key) throws Exception {
        return StreamUtils.copyToString(
                        new ClassPathResource("workflows/eservice-workflow.yaml").getInputStream(),
                        StandardCharsets.UTF_8)
                .replace("\"E_SERVICE_DEMANDE\"", "\"" + key + "\"");
    }
}
