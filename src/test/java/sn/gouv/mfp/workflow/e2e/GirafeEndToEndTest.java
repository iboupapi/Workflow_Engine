package sn.gouv.mfp.workflow.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StreamUtils;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.WorkflowDefinitionLoaderService;
import sn.gouv.mfp.workflow.service.WorkflowExecutionService;

/**
 * Tests End-to-End (E2E) — Sprint 9 — Jalon C : Dossier d'évaluation.
 *
 * <p>Scénario complet de validation d'un acte administratif dans GIRAFE v2 :
 * <ol>
 *   <li>L'agent de bureau initie l'acte (AGENT_BUREAU → CHEF_BUREAU)</li>
 *   <li>Le chef de bureau valide (CHEF_BUREAU → CHEF_DIVISION)</li>
 *   <li>Le chef de division transmet (CHEF_DIVISION → S_VISA)</li>
 *   <li>Le S-Visa aiguille selon le circuit :
 *     <ul>
 *       <li>COURT → DGFP directement</li>
 *       <li>LONG  → DS → DPB → DGFP</li>
 *       <li>PLUS_LONG → DPR → DS → DPB → DGFP</li>
 *     </ul>
 *   </li>
 *   <li>Fin commune : DGFP → SG_CABINET → MINISTRE → SGG → NUMEROTEUR</li>
 *   <li>À la validation du NUMEROTEUR : ASSIGN_NUMBER + GENERATE_DOCUMENT</li>
 *   <li>Dossier en statut COMPLETED, document PDF généré avec numéro officiel</li>
 * </ol>
 *
 * <p>Ce test charge la définition réelle {@code girafe-workflow-v2.yaml} et couvre
 * les critères d'acceptation BF-28 (numérotation automatique) et BF-29 (génération PDF).
 */
@SpringBootTest
@Transactional
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("E2E — Girafe v2 : Circuit de validation des actes administratifs")
class GirafeEndToEndTest {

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

    @BeforeEach
    void chargerDefinition() throws Exception {
        loaderService.loadAndSaveYamlDefinition(girafeV2Yaml());
    }

    // =========================================================================
    // SCÉNARIO 1 — Circuit COURT : AGENT_BUREAU → ... → OFFICIEL_VALIDE
    // =========================================================================

    @Test
    @Order(1)
    @DisplayName("E2E-G1 : Circuit COURT — chemin complet jusqu'à OFFICIEL_VALIDE avec PDF")
    void circuitCourt_cheminComplet_officielValideAvecPdf() {
        // --- Étape 1 : Initiation par l'agent de bureau ---
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "agent-bureau-01",
                Map.of("circuit", "COURT", "natureActe", "AVANCEMENT_GRADE"),
                "AGENT_BUREAU");

        assertThat(instance.getCurrentStepKey()).isEqualTo("AGENT_BUREAU");
        assertThat(instance.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
        assertThat(instance.getVariables()).containsEntry("circuit", "COURT");
        assertThat(instance.getInitiatorId()).isEqualTo("agent-bureau-01");

        UUID instanceId = instance.getId();

        // --- Étape 2 : Validation Agent Bureau → Chef Bureau ---
        avancer(instanceId, "VALIDER", "agent-bureau-01");
        assertEtape(instanceId, "CHEF_BUREAU");

        // --- Étape 3 : Validation Chef Bureau → Chef Division ---
        avancer(instanceId, "VALIDER", "chef-bureau-01");
        assertEtape(instanceId, "CHEF_DIVISION");

        // --- Étape 4 : Validation Chef Division → S_VISA ---
        avancer(instanceId, "VALIDER", "chef-division-01");
        assertEtape(instanceId, "S_VISA");

        // --- Étape 5 (aiguillage COURT) : S_VISA → DGFP (sans DPR/DS/DPB) ---
        avancer(instanceId, "VALIDER", "s-visa-01");
        assertEtape(instanceId, "DGFP");

        // --- Étape 6 : DGFP → SG_CABINET ---
        avancer(instanceId, "VALIDER", "dgfp-01");
        assertEtape(instanceId, "SG_CABINET");

        // --- Étape 7 : SG_CABINET → MINISTRE ---
        avancer(instanceId, "VALIDER", "sg-cabinet-01");
        assertEtape(instanceId, "MINISTRE");

        // --- Étape 8 : MINISTRE → SGG ---
        avancer(instanceId, "VALIDER", "ministre-01");
        assertEtape(instanceId, "SGG");

        // --- Étape 9 : SGG → NUMEROTEUR ---
        avancer(instanceId, "VALIDER", "sgg-01");
        assertEtape(instanceId, "NUMEROTEUR");

        // --- Étape 10 : NUMEROTEUR → OFFICIEL_VALIDE (effets : ASSIGN_NUMBER + GENERATE_DOCUMENT) ---
        avancer(instanceId, "VALIDER", "numeroteur-01");

        // Vérification du statut final
        WorkflowInstance final_ = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(final_.getCurrentStepKey()).isEqualTo("OFFICIEL_VALIDE");
        assertThat(final_.getStatus()).isEqualTo(InstanceStatus.COMPLETED);

        // Vérification du document PDF généré (BF-29)
        GeneratedDocument doc = documentRepository.findByInstanceId(instanceId).orElseThrow();
        assertThat(doc.getDocumentNumber()).isNotBlank();
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);
        assertThat(doc.getSha256Hash()).isNotBlank();
        assertThat(doc.getCodeVerification()).isNotBlank();
        assertThat(doc.getFilename()).isNotBlank();

        // Vérification de l'historique complet (BF-14 : traçabilité)
        List<WorkflowHistory> historique = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        assertThat(historique).isNotEmpty();

        // L'historique doit contenir les étapes clés du parcours
        List<String> actionsExecutees = historique.stream()
                .map(WorkflowHistory::getAction)
                .toList();
        assertThat(actionsExecutees).contains("INITIATION", "VALIDER");
    }

    // =========================================================================
    // SCÉNARIO 2 — Circuit LONG : via DS → DPB → DGFP
    // =========================================================================

    @Test
    @Order(2)
    @DisplayName("E2E-G2 : Circuit LONG — passe par DS et DPB avant DGFP")
    void circuitLong_passeParDsEtDpb() {
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "agent-bureau-02",
                Map.of("circuit", "LONG", "natureActe", "INTEGRATION_CORPS"),
                "AGENT_BUREAU");

        UUID instanceId = instance.getId();
        allerJusquAuVisa(instanceId);

        // Aiguillage LONG : S_VISA → DS
        avancer(instanceId, "VALIDER", "s-visa-01");
        assertEtape(instanceId, "DS");

        // DS → DPB
        avancer(instanceId, "VALIDER", "ds-01");
        assertEtape(instanceId, "DPB");

        // DPB → DGFP
        avancer(instanceId, "VALIDER", "dpb-01");
        assertEtape(instanceId, "DGFP");

        // Fin commune : DGFP → SG_CABINET
        avancer(instanceId, "VALIDER", "dgfp-01");
        assertEtape(instanceId, "SG_CABINET");
    }

    // =========================================================================
    // SCÉNARIO 3 — Circuit PLUS_LONG : via DPR → DS → DPB → DGFP
    // =========================================================================

    @Test
    @Order(3)
    @DisplayName("E2E-G3 : Circuit PLUS_LONG — passe par DPR, DS, DPB avant DGFP")
    void circuitPlusLong_passeParDprDsDpb() {
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "agent-bureau-03",
                Map.of("circuit", "PLUS_LONG", "natureActe", "RETRAITE"),
                "AGENT_BUREAU");

        UUID instanceId = instance.getId();
        allerJusquAuVisa(instanceId);

        // Aiguillage PLUS_LONG : S_VISA → DPR
        avancer(instanceId, "VALIDER", "s-visa-01");
        assertEtape(instanceId, "DPR");

        // DPR → DS
        avancer(instanceId, "VALIDER", "dpr-01");
        assertEtape(instanceId, "DS");

        // DS → DPB
        avancer(instanceId, "VALIDER", "ds-01");
        assertEtape(instanceId, "DPB");

        // DPB → DGFP
        avancer(instanceId, "VALIDER", "dpb-01");
        assertEtape(instanceId, "DGFP");
    }

    // =========================================================================
    // SCÉNARIO 4 — Rejet au S-VISA : retour au Chef de Division
    // =========================================================================

    @Test
    @Order(4)
    @DisplayName("E2E-G4 : Rejet au S-VISA — retour au Chef Division, dossier toujours ACTIVE")
    void rejetAuSVisa_retourChefDivision() {
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "agent-bureau-04",
                Map.of("circuit", "COURT"),
                "AGENT_BUREAU");

        UUID instanceId = instance.getId();
        allerJusquAuVisa(instanceId);

        // Rejet par le S-VISA
        WorkflowInstance apresRejet = executionService.executeTransition(
                instanceId, "REJETER", "s-visa-01", "Dossier incomplet — pièces manquantes", null);

        assertThat(apresRejet.getCurrentStepKey()).isEqualTo("CHEF_DIVISION");
        assertThat(apresRejet.getStatus()).isEqualTo(InstanceStatus.ACTIVE);

        // Vérification de l'historique : l'action REJETER doit être tracée
        List<WorkflowHistory> historique = historyRepository.findByInstanceIdOrderByTimestampAsc(instanceId);
        assertThat(historique)
                .filteredOn(h -> "REJETER".equals(h.getAction()))
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.getFromStep()).isEqualTo("S_VISA");
                    assertThat(h.getToStep()).isEqualTo("CHEF_DIVISION");
                    assertThat(h.getComment()).contains("Dossier incomplet");
                });
    }

    // =========================================================================
    // SCÉNARIO 5 — Rejet vers l'initiateur depuis CHEF_BUREAU
    // =========================================================================

    @Test
    @Order(5)
    @DisplayName("E2E-G5 : Rejet par Chef Bureau — retour à l'initiateur (AGENT_BUREAU)")
    void rejetParChefBureau_retourInitiateur() {
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "agent-bureau-05",
                Map.of("circuit", "COURT"),
                "AGENT_BUREAU");

        UUID instanceId = instance.getId();
        avancer(instanceId, "VALIDER", "agent-bureau-05"); // → CHEF_BUREAU
        assertEtape(instanceId, "CHEF_BUREAU");

        WorkflowInstance apresRejet = executionService.executeTransition(
                instanceId, "REJETER", "chef-bureau-01", "Motif invalide", null);

        // FROM_START : retour à l'étape de départ (AGENT_BUREAU)
        assertThat(apresRejet.getCurrentStepKey()).isEqualTo("AGENT_BUREAU");
        assertThat(apresRejet.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }

    // =========================================================================
    // SCÉNARIO 6 — Point d'entrée alternatif : Chef de Bureau
    // =========================================================================

    @Test
    @Order(6)
    @DisplayName("E2E-G6 : Point d'entrée alternatif CHEF_BUREAU")
    void pointEntreeAlternatif_chefBureau() {
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "chef-bureau-special",
                Map.of("circuit", "COURT"),
                "CHEF_BUREAU");

        assertThat(instance.getCurrentStepKey()).isEqualTo("CHEF_BUREAU");
        assertThat(instance.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
    }

    // =========================================================================
    // SCÉNARIO 7 — Numérotation automatique : vérification du numéro officiel
    // =========================================================================

    @Test
    @Order(7)
    @DisplayName("E2E-G7 : Numérotation automatique (BF-28) — format ACTE-{YYYY}-{DIRECTION}-{SEQ}")
    void numerotationAutomatique_formatCorrect() {
        WorkflowInstance instance = executionService.startWorkflow(
                "GIRAFE_ACTES",
                "agent-bureau-07",
                Map.of("circuit", "COURT", "natureActe", "TEST_NUM"),
                "AGENT_BUREAU");

        UUID instanceId = instance.getId();
        parcourirCircuitCourtComplet(instanceId, "agent-bureau-07");

        GeneratedDocument doc = documentRepository.findByInstanceId(instanceId).orElseThrow();
        // BF-28 : numérotation automatique — le numéro commence par ACTE-
        assertThat(doc.getDocumentNumber()).isNotBlank();
        assertThat(doc.getDocumentNumber()).startsWith("ACTE-");
        // BF-29 : PDF généré avec métadonnées complètes
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);
        assertThat(doc.getFilename()).isNotBlank();
        // Le YAML Girafe active le cachet (image fixture) et le QR public.
        assertThat(doc.getCodeVerification()).isNotBlank();
    }

    // =========================================================================
    // Méthodes utilitaires
    // =========================================================================

    /** Fait avancer le dossier d'une transition. */
    private void avancer(UUID instanceId, String action, String acteur) {
        executionService.executeTransition(instanceId, action, acteur, null, null);
    }

    /** Assertit que le dossier est à l'étape attendue. */
    private void assertEtape(UUID instanceId, String etapeAttendue) {
        assertThat(instanceRepository.findById(instanceId).orElseThrow().getCurrentStepKey())
                .isEqualTo(etapeAttendue);
    }

    /** Avance jusqu'à l'étape S_VISA (parcours initial commun à tous les circuits). */
    private void allerJusquAuVisa(UUID instanceId) {
        avancer(instanceId, "VALIDER", "agent-bureau-01");  // → CHEF_BUREAU
        avancer(instanceId, "VALIDER", "chef-bureau-01");   // → CHEF_DIVISION
        avancer(instanceId, "VALIDER", "chef-division-01"); // → S_VISA
        assertEtape(instanceId, "S_VISA");
    }

    /** Parcours complet du circuit COURT jusqu'à OFFICIEL_VALIDE. */
    private void parcourirCircuitCourtComplet(UUID instanceId, String agentBureau) {
        avancer(instanceId, "VALIDER", agentBureau);        // → CHEF_BUREAU
        avancer(instanceId, "VALIDER", "chef-bureau-01");   // → CHEF_DIVISION
        avancer(instanceId, "VALIDER", "chef-division-01"); // → S_VISA
        avancer(instanceId, "VALIDER", "s-visa-01");        // → DGFP (circuit COURT)
        avancer(instanceId, "VALIDER", "dgfp-01");          // → SG_CABINET
        avancer(instanceId, "VALIDER", "sg-cabinet-01");    // → MINISTRE
        avancer(instanceId, "VALIDER", "ministre-01");      // → SGG
        avancer(instanceId, "VALIDER", "sgg-01");           // → NUMEROTEUR
        avancer(instanceId, "VALIDER", "numeroteur-01");    // → OFFICIEL_VALIDE
    }

    /** Charge le YAML Girafe v2 depuis les ressources de test. */
    private String girafeV2Yaml() throws Exception {
        return StreamUtils.copyToString(
                new ClassPathResource("workflows/girafe-workflow-v2.yaml").getInputStream(),
                StandardCharsets.UTF_8);
    }
}
