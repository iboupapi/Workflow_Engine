package sn.gouv.mfp.workflow.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StreamUtils;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.request.FormSchema;
import sn.gouv.mfp.workflow.domain.request.RequestType;
import sn.gouv.mfp.workflow.domain.request.RequestTypeStatus;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.repository.FormSchemaRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeVersionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.WorkflowDefinitionLoaderService;
import sn.gouv.mfp.workflow.service.WorkflowExecutionService;
import sn.gouv.mfp.workflow.service.RequestSubmissionService;
import sn.gouv.mfp.workflow.domain.request.RequestSubmissionStatus;

/**
 * Tests End-to-End (E2E) — Sprint 9 — Jalon C : Dossier d'évaluation.
 *
 * <p>Scénario complet de traitement d'une demande citoyenne dans E-Services v2 :
 *
 * <pre>
 * 1. Consultation du catalogue (types publiés)
 * 2. Dépôt du dossier par le citoyen → statut SOUMIS (DEPOT_CITOYEN → CHEF_DIVISION)
 * 3. Instruction par le chef de division :
 *    a. Imputation à un agent traitant (IMPUTER)
 *    b. Traitement par l'agent et transmission (VALIDER → CHEF_DIVISION)
 * 4. Validation chef de division → DLEC → DGFP → SG
 * 5. Le SG crée un projet de lettre (action LETTRE + effet CREER_ENFANT)
 * 6. Circuit des stations du projet de lettre (STATION_1 → STATION_5)
 * 7. Délivrance finale (DELIVRE) + clôture du dossier parent (CLOTURE)
 * 8. Vérification publique par QR code (codeVerification)
 * </pre>
 *
 * <p>Les critères d'acceptation BF-15 (événements de traitement), BF-16 (historisation),
 * BF-20 à BF-26 (projet de lettre), BF-25 (clôture parent), BF-26 (QR code) sont
 * vérifiés par ce test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("E2E — E-Services v2 : Circuit des demandes citoyennes")
class EServicesEndToEndTest {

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

    @Autowired private MockMvc mockMvc;
    @Autowired private RequestSubmissionService submissionService;
    @Autowired private WorkflowDefinitionRepository definitionRepository;
    @Autowired private RequestTypeRepository requestTypeRepository;
    @Autowired private RequestTypeVersionRepository requestTypeVersionRepository;
    @Autowired private FormSchemaRepository formSchemaRepository;

    /** Clé unique pour ce test (évite les conflits de définition entre tests). */
    private String eserviceKey;
    private String projetLettreKey;

    @BeforeEach
    void chargerDefinitions() throws Exception {
        // Clé unique pour isoler chaque test
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        eserviceKey = "E_SERVICE_E2E_" + suffix;
        projetLettreKey = "PROJET_LETTRE_E2E_" + suffix;

        // Chargement du workflow E-Services v2 (renommé pour isolation)
        String eserviceYaml = StreamUtils.copyToString(
                new ClassPathResource("workflows/eservice-workflow-v2.yaml").getInputStream(),
                StandardCharsets.UTF_8)
                .replace("\"E_SERVICE_DEMANDE\"", "\"" + eserviceKey + "\"")
                .replace("workflowKey: \"PROJET_LETTRE\"", "workflowKey: \"" + projetLettreKey + "\"");

        // Chargement du workflow Projet de Lettre (renommé pour isolation)
        String lettreYaml = StreamUtils.copyToString(
                new ClassPathResource("workflows/projet-lettre-workflow.yaml").getInputStream(),
                StandardCharsets.UTF_8)
                .replace("\"PROJET_LETTRE\"", "\"" + projetLettreKey + "\"");

        loaderService.loadAndSaveYamlDefinition(lettreYaml);
        loaderService.loadAndSaveYamlDefinition(eserviceYaml);

        WorkflowDefinition definition = definitionRepository.findByKeyAndVersion(eserviceKey, 1).orElseThrow();
        RequestType type = new RequestType();
        type.setKey("E2E_" + suffix.toUpperCase());
        type.setLabel("Demande de démonstration E2E");
        type.setCategory("Démonstration");
        type.setStatus(RequestTypeStatus.PUBLISHED);
        type = requestTypeRepository.saveAndFlush(type);
        FormSchema schema = new FormSchema();
        schema.setJsonSchema(Map.of(
                "$schema", "https://json-schema.org/draft/2020-12/schema",
                "type", "object",
                "properties", Map.of("objet", Map.of("type", "string")),
                "required", List.of("objet"),
                "additionalProperties", false));
        schema = formSchemaRepository.saveAndFlush(schema);
        RequestTypeVersion version = new RequestTypeVersion();
        version.setRequestType(type);
        version.setVersion(1);
        version.setFormSchema(schema);
        version.setDefinition(definition);
        version.setPublishedAt(Instant.now());
        requestTypeVersionRepository.saveAndFlush(version);
    }

    // =========================================================================
    // SCÉNARIO 1 — Parcours heureux complet : dépôt → délivrance → QR code
    // =========================================================================

    @Test
    @Order(1)
    @DisplayName("E2E-ES1 : Parcours heureux complet — SOUMIS → DELIVRE + CLOTURE + QR code")
    void parcoursHeureux_soumisPuisDelivreEtCloture() {
        // --- Étape 1 : Dépôt du dossier par le citoyen ---
        // Consultation du catalogue publié puis dépôt via le service métier des demandes.
        assertThat(submissionService.publishedTypes()).anySatisfy(type ->
                assertThat(type.key()).isEqualTo("E2E_" + eserviceKey.substring("E_SERVICE_E2E_".length()).toUpperCase()));
        var publishedForm = submissionService.activeForm(
                "E2E_" + eserviceKey.substring("E_SERVICE_E2E_".length()).toUpperCase());
        assertThat(publishedForm.schema()).containsKey("properties");
        var submission = submissionService.submit(publishedForm.typeKey(), Map.of("objet", "Attestation"), "citoyen-01");
        assertThat(submission.status()).isEqualTo(RequestSubmissionStatus.SUBMITTED);
        WorkflowInstance dossier = instanceRepository.findById(submission.instanceId()).orElseThrow();

        assertThat(dossier.getCurrentStepKey()).isEqualTo("DEPOT_CITOYEN");
        assertThat(dossier.getStatus()).isEqualTo(InstanceStatus.ACTIVE);
        UUID dossierId = dossier.getId();

        // --- Étape 2 : Soumission → Chef de Division ---
        avancer(dossierId, "SOUMETTRE", "citoyen-01");
        assertEtape(dossierId, "CHEF_DIVISION");

        // --- Étape 3 : Imputation à un agent traitant ---
        executionService.executeTransition(
                dossierId, "IMPUTER", "chef-division-01", null,
                Map.of("assignee", "agent-traitement-01"));
        assertEtape(dossierId, "AGENT_TRAITEMENT");

        // --- Étape 4 : Traitement par l'agent → Chef Division (setsHandler = AGENT_TRAITEMENT) ---
        avancer(dossierId, "VALIDER", "agent-traitement-01");
        assertEtape(dossierId, "CHEF_DIVISION");

        // Vérification que le handler est bien mémorisé (recette 6.5)
        WorkflowInstance apresTraitement = instanceRepository.findById(dossierId).orElseThrow();
        assertThat(apresTraitement.getHandlerStepKey()).isEqualTo("AGENT_TRAITEMENT");

        // --- Étape 5 : Validation Chef Division → DLEC ---
        // Le chef valide avec setsHandler=true (sans assignee : traitement direct du chef)
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        assertEtape(dossierId, "DLEC");

        // --- Étape 6 : DLEC → DGFP ---
        avancer(dossierId, "VALIDER", "dlec-01");
        assertEtape(dossierId, "DGFP");

        // --- Étape 7 : DGFP → SG ---
        avancer(dossierId, "VALIDER", "dgfp-01");
        assertEtape(dossierId, "SG");

        // --- Étape 8 : SG crée le projet de lettre (effet CREER_ENFANT) ---
        executionService.executeTransition(
                dossierId, "LETTRE", "sg-01", "Projet de lettre initié pour ce dossier.", null);

        // Vérification du statut du dossier parent
        WorkflowInstance parentApresLettre = instanceRepository.findById(dossierId).orElseThrow();
        assertThat(parentApresLettre.getStatus()).isEqualTo(InstanceStatus.LETTRE);

        // Vérification que le projet enfant a été créé
        WorkflowInstance projetLettre = instanceRepository.findByParentInstanceId(dossierId).orElseThrow();
        UUID projetId = projetLettre.getId();
        assertThat(projetLettre.getStatus()).isEqualTo(InstanceStatus.EN_CIRCUIT);
        assertThat(projetLettre.getCurrentStepKey()).isEqualTo("STATION_1");
        assertThat(projetLettre.getInitiatorId()).isEqualTo("citoyen-01"); // héritage du parent

        // --- Étapes 9-12 : Circuit des stations du projet de lettre ---
        // STATION_1 a requiredDataOnValidate: [stationType] — il faut fournir la variable
        executionService.executeTransition(projetId, "VALIDER", "agent-bureau-01", null,
                Map.of("stationType", "STANDARD")); // STATION_1 → STATION_2
        assertEtape(projetId, "STATION_2");

        avancer(projetId, "VALIDER", "agent-bureau-01"); // STATION_2 → STATION_3
        assertEtape(projetId, "STATION_3");

        avancer(projetId, "VALIDER", "agent-bureau-01"); // STATION_3 → STATION_4
        assertEtape(projetId, "STATION_4");

        avancer(projetId, "VALIDER", "agent-bureau-01"); // STATION_4 → STATION_5
        assertEtape(projetId, "STATION_5");

        // --- Étape 13 : Délivrance finale (ASSIGN_NUMBER + GENERATE_DOCUMENT + CLOTURE_PARENT) ---
        avancer(projetId, "VALIDER", "agent-bureau-01"); // STATION_5 → STATION_FINALE

        // Vérification du statut du projet livré (DELIVRE)
        WorkflowInstance projetFinal = instanceRepository.findById(projetId).orElseThrow();
        assertThat(projetFinal.getCurrentStepKey()).isEqualTo("STATION_FINALE");
        assertThat(projetFinal.getStatus()).isEqualTo(InstanceStatus.DELIVRE);

        // Vérification que le dossier parent est clôturé (CLOTURE_PARENT)
        WorkflowInstance parentFinal = instanceRepository.findById(dossierId).orElseThrow();
        assertThat(parentFinal.getStatus()).isEqualTo(InstanceStatus.CLOTURE);

        // Vérification du document généré (GENERATE_DOCUMENT)
        GeneratedDocument doc = documentRepository.findByInstanceId(projetId).orElseThrow();
        assertThat(doc.getDocumentNumber()).isNotBlank();
        assertThat(doc.getDocumentNumber()).startsWith("LETTRE-");
        assertThat(doc.getMimeType()).isEqualTo("application/pdf");
        assertThat(doc.getSizeBytes()).isGreaterThan(0);

        // --- Étape 14 : Vérification publique par QR code (Sprint 8, BF-26) ---
        assertThat(doc.getCodeVerification()).isNotBlank();
        // Le code de vérification doit être retrouvable par le dépôt
        GeneratedDocument docVerifie = documentRepository
                .findByCodeVerification(doc.getCodeVerification()).orElseThrow();
        assertThat(docVerifie.getDocumentNumber()).isEqualTo(doc.getDocumentNumber());
        try {
            mockMvc.perform(get("/api/public/verify/{code}", doc.getCodeVerification()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.documentNumber").value(doc.getDocumentNumber()))
                    .andExpect(jsonPath("$.status").value("VALID"));
        } catch (Exception e) {
            throw new AssertionError("La vérification publique par QR doit répondre 200", e);
        }
    }

    // =========================================================================
    // SCÉNARIO 2 — Rejet DLEC vers l'agent responsable (RESPONSABLE_TRAITEMENT)
    // =========================================================================

    @Test
    @Order(2)
    @DisplayName("E2E-ES2 : Rejet DLEC → RESPONSABLE_TRAITEMENT (traitement délégué)")
    void rejetDlec_retourAgentResponsable() {
        WorkflowInstance dossier = executionService.startWorkflow(
                eserviceKey, "citoyen-02", null, "DEPOT_CITOYEN");
        UUID dossierId = dossier.getId();

        avancer(dossierId, "SOUMETTRE", "citoyen-02");

        // Traitement délégué : imputation → agent → validation
        executionService.executeTransition(dossierId, "IMPUTER", "chef-division-01", null,
                Map.of("assignee", "agent-traitement-02"));
        avancer(dossierId, "VALIDER", "agent-traitement-02");
        // Chef valide vers DLEC (sans setsHandler ici car assignee non null)
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        assertEtape(dossierId, "DLEC");

        // Rejet par la DLEC vers le responsable du traitement
        WorkflowInstance apresRejet = executionService.executeTransition(
                dossierId, "REJET", "dlec-01", "Documents insuffisants", null);

        // Doit revenir à l'étape du responsable de traitement
        assertThat(apresRejet.getStatus()).isEqualTo(InstanceStatus.ACTIVE);

        // Vérification de l'historique (BF-16 : RECORD_REJECT)
        List<WorkflowHistory> historique = historyRepository.findByInstanceIdOrderByTimestampAsc(dossierId);
        assertThat(historique)
                .filteredOn(h -> "REJET".equals(h.getAction()))
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.getFromStep()).isEqualTo("DLEC");
                    assertThat(h.getComment()).contains("insuffisants");
                });
    }

    // =========================================================================
    // SCÉNARIO 3 — Rejet usager (REJET_USAGER) : demande de correction au citoyen
    // =========================================================================

    @Test
    @Order(3)
    @DisplayName("E2E-ES3 : REJET_USAGER par DLEC — retour au citoyen pour correction (FRM-04)")
    void rejetUsager_retourCitoyen_puisResoumission() {
        WorkflowInstance dossier = executionService.startWorkflow(
                eserviceKey, "citoyen-03", null, "DEPOT_CITOYEN");
        UUID dossierId = dossier.getId();

        avancer(dossierId, "SOUMETTRE", "citoyen-03");

        // Traitement direct : chef valide sans délégation
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        assertEtape(dossierId, "DLEC");

        // Rejet usager par la DLEC (demande de correction)
        WorkflowInstance apresCorrection = executionService.executeTransition(
                dossierId, "REJET_USAGER", "dlec-01", "Pièce d'identité illisible", null);

        // Le dossier revient au citoyen (DEPOT_CITOYEN) et reste ACTIVE
        assertThat(apresCorrection.getCurrentStepKey()).isEqualTo("DEPOT_CITOYEN");
        assertThat(apresCorrection.getStatus()).isEqualTo(InstanceStatus.ACTIVE);

        // Resoumission par le citoyen après correction
        WorkflowInstance apresSoumission = executionService.executeTransition(
                dossierId, "SOUMETTRE", "citoyen-03", null, null);
        assertThat(apresSoumission.getCurrentStepKey()).isEqualTo("CHEF_DIVISION");
    }

    // =========================================================================
    // SCÉNARIO 4 — Commission DGFP (BF-15) : événement de traitement
    // =========================================================================

    @Test
    @Order(4)
    @DisplayName("E2E-ES4 : Commission DGFP (BF-15) — historisation sans changement d'étape")
    void commissionDgfp_historiqueEnregistre() {
        WorkflowInstance dossier = executionService.startWorkflow(
                eserviceKey, "citoyen-04", null, "DEPOT_CITOYEN");
        UUID dossierId = dossier.getId();

        avancer(dossierId, "SOUMETTRE", "citoyen-04");
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        avancer(dossierId, "VALIDER", "dlec-01");
        assertEtape(dossierId, "DGFP");

        // Envoi en commission (BF-15 : événement sans changement d'étape)
        WorkflowInstance apresCommission = executionService.executeTransition(
                dossierId, "COMMISSION", "dgfp-01", "Dossier soumis à la commission paritaire", null);

        // L'étape ne change pas
        assertThat(apresCommission.getCurrentStepKey()).isEqualTo("DGFP");
        assertThat(apresCommission.getStatus()).isEqualTo(InstanceStatus.ACTIVE);

        // L'événement est historisé (BF-16 : RECORD_COMMISSION)
        List<WorkflowHistory> historique = historyRepository.findByInstanceIdOrderByTimestampAsc(dossierId);
        assertThat(historique)
                .filteredOn(h -> "COMMISSION".equals(h.getAction()))
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.getFromStep()).isEqualTo("DGFP");
                    assertThat(h.getToStep()).isEqualTo("DGFP");
                    assertThat(h.getComment()).contains("commission paritaire");
                });
    }

    // =========================================================================
    // SCÉNARIO 5 — Validation directe SG (sans projet de lettre)
    // =========================================================================

    @Test
    @Order(5)
    @DisplayName("E2E-ES5 : SG valide directement — dossier COMPLETED sans projet de lettre")
    void sgValidationDirecte_dossierCompleted() {
        WorkflowInstance dossier = executionService.startWorkflow(
                eserviceKey, "citoyen-05", null, "DEPOT_CITOYEN");
        UUID dossierId = dossier.getId();

        avancer(dossierId, "SOUMETTRE", "citoyen-05");
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        avancer(dossierId, "VALIDER", "dlec-01");
        avancer(dossierId, "VALIDER", "dgfp-01");
        assertEtape(dossierId, "SG");

        // Validation directe sans projet de lettre
        avancer(dossierId, "VALIDER", "sg-01");

        WorkflowInstance final_ = instanceRepository.findById(dossierId).orElseThrow();
        assertThat(final_.getCurrentStepKey()).isEqualTo("DEMANDE_TRAITEE");
        assertThat(final_.getStatus()).isEqualTo(InstanceStatus.COMPLETED);

        // Aucun projet enfant créé
        assertThat(instanceRepository.findByParentInstanceId(dossierId)).isEmpty();
    }

    // =========================================================================
    // SCÉNARIO 6 — Rejet station projet de lettre : retour à la station précédente
    // =========================================================================

    @Test
    @Order(6)
    @DisplayName("E2E-ES6 : Rejet entre stations du projet de lettre (BF-23)")
    void rejetEntrStations_retourStationPrecedente() {
        // Aller jusqu'à la création du projet de lettre
        WorkflowInstance dossier = executionService.startWorkflow(
                eserviceKey, "citoyen-06", null, "DEPOT_CITOYEN");
        UUID dossierId = dossier.getId();

        avancer(dossierId, "SOUMETTRE", "citoyen-06");
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        avancer(dossierId, "VALIDER", "dlec-01");
        avancer(dossierId, "VALIDER", "dgfp-01");
        executionService.executeTransition(
                dossierId, "LETTRE", "sg-01", "Projet de lettre pour test rejet.", null);

        WorkflowInstance projet = instanceRepository.findByParentInstanceId(dossierId).orElseThrow();
        UUID projetId = projet.getId();

        // Avancer jusqu'à STATION_3
        // STATION_1 exige stationType (requiredDataOnValidate)
        executionService.executeTransition(projetId, "VALIDER", "agent-bureau-01", null,
                Map.of("stationType", "STANDARD")); // STATION_1 → STATION_2
        avancer(projetId, "VALIDER", "agent-bureau-01"); // STATION_2 → STATION_3

        // Rejet à STATION_3 → retour STATION_2 (avec RECORD_REJECT)
        WorkflowInstance apresRejet = executionService.executeTransition(
                projetId, "REJETER", "agent-bureau-01", "Contenu incomplet", null);

        assertThat(apresRejet.getCurrentStepKey()).isEqualTo("STATION_2");
        assertThat(apresRejet.getStatus()).isEqualTo(InstanceStatus.EN_CIRCUIT);

        // Vérification de l'historique RECORD_REJECT
        List<WorkflowHistory> historique = historyRepository.findByInstanceIdOrderByTimestampAsc(projetId);
        assertThat(historique)
                .filteredOn(h -> "REJETER".equals(h.getAction()))
                .singleElement()
                .satisfies(h -> assertThat(h.getFromStep()).isEqualTo("STATION_3"));
    }

    // =========================================================================
    // SCÉNARIO 7 — Tracabilité complète : audit de l'historique
    // =========================================================================

    @Test
    @Order(7)
    @DisplayName("E2E-ES7 : Traçabilité complète — audit historique du parcours")
    void tracabiliteComplete_historiqueAudit() {
        WorkflowInstance dossier = executionService.startWorkflow(
                eserviceKey, "citoyen-07", null, "DEPOT_CITOYEN");
        UUID dossierId = dossier.getId();

        avancer(dossierId, "SOUMETTRE", "citoyen-07");
        executionService.executeTransition(dossierId, "VALIDER", "chef-division-01", null, null);
        avancer(dossierId, "VALIDER", "dlec-01");
        avancer(dossierId, "VALIDER", "dgfp-01");
        avancer(dossierId, "VALIDER", "sg-01"); // Validation directe

        List<WorkflowHistory> historique = historyRepository.findByInstanceIdOrderByTimestampAsc(dossierId);

        // L'historique doit contenir toutes les transitions
        assertThat(historique).hasSizeGreaterThanOrEqualTo(5);

        // La première entrée est INITIATION
        assertThat(historique.get(0).getAction()).isEqualTo("INITIATION");
        assertThat(historique.get(0).getActorId()).isEqualTo("citoyen-07");

        // Chaque entrée doit avoir un horodatage
        historique.forEach(h -> assertThat(h.getTimestamp()).isNotNull());

        // Chaque entrée doit référencer from_step et to_step
        historique.stream()
                .filter(h -> !"INITIATION".equals(h.getAction()))
                .forEach(h -> {
                    assertThat(h.getFromStep()).isNotBlank();
                    assertThat(h.getToStep()).isNotBlank();
                });
    }

    // =========================================================================
    // Méthodes utilitaires
    // =========================================================================

    private void avancer(UUID instanceId, String action, String acteur) {
        executionService.executeTransition(instanceId, action, acteur, null, null);
    }

    private void assertEtape(UUID instanceId, String etapeAttendue) {
        assertThat(instanceRepository.findById(instanceId).orElseThrow().getCurrentStepKey())
                .isEqualTo(etapeAttendue);
    }
}
