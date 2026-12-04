package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.definition.StepType;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.FormSchema;
import sn.gouv.mfp.workflow.domain.request.RequestCategory;
import sn.gouv.mfp.workflow.domain.request.RequestType;
import sn.gouv.mfp.workflow.domain.request.RequestTypeStatus;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.domain.request.RequiredDocument;
import sn.gouv.mfp.workflow.exception.FormSchemaValidationException;
import sn.gouv.mfp.workflow.repository.FormSchemaRepository;
import sn.gouv.mfp.workflow.repository.RequestCategoryRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeVersionRepository;
import sn.gouv.mfp.workflow.repository.RequiredDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;
import sn.gouv.mfp.workflow.service.RequestSubmissionService.FormView;
import sn.gouv.mfp.workflow.service.RequestSubmissionService.SubmissionView;
import sn.gouv.mfp.workflow.service.RequestSubmissionService.TypeView;

/**
 * Sprint 7 — Catalogue complet, pièces requises, numérotation et échéance des dossiers.
 */
@SpringBootTest
@Transactional
class WorkflowCatalogTest {

    @Autowired
    private RequestSubmissionService submissionService;

    @Autowired
    private RequestCategoryRepository categoryRepository;

    @Autowired
    private RequestTypeRepository typeRepository;

    @Autowired
    private RequestTypeVersionRepository versionRepository;

    @Autowired
    private FormSchemaRepository schemaRepository;

    @Autowired
    private RequiredDocumentRepository requiredDocumentRepository;

    @Autowired
    private WorkflowDefinitionRepository definitionRepository;

    @Autowired
    private WorkflowStepRepository stepRepository;

    @Autowired
    private WorkflowInstanceRepository instanceRepository;

    @Autowired
    private RequestAttachmentService attachmentService;

    private static final Map<String, Object> FORM_SCHEMA = Map.of(
            "$schema", "https://json-schema.org/draft/2020-12/schema",
            "type", "object",
            "properties", Map.of(
                    "motif", Map.of("type", "string"),
                    "BULLETIN_PAIE", Map.of("type", "string")),
            "required", List.of("motif"),
            "additionalProperties", false);

    @Test
    void catalogAndEnrichedTypes_shouldBeCreatedAndConsulted() {
        RequestCategory category = new RequestCategory();
        category.setCode("RH");
        category.setLabel("Ressources Humaines");
        category.setDescription("Démarches RH de l'administration");
        category = categoryRepository.saveAndFlush(category);

        RequestType type = new RequestType();
        type.setKey("CONGE_ANNUEL");
        type.setLabel("Demande de congé annuel");
        type.setCategoryEntity(category);
        type.setProcessingDelayDays(15);
        type.setAssignedServiceId("DRH_BUREAU_CONGES");
        type.setNotes("Délai indicatif de 15 jours.");
        type.setStatus(RequestTypeStatus.PUBLISHED);
        type = typeRepository.saveAndFlush(type);

        FormSchema schema = new FormSchema();
        schema.setJsonSchema(FORM_SCHEMA);
        schemaRepository.saveAndFlush(schema);

        WorkflowDefinition def = new WorkflowDefinition();
        def.setKey("CIRCUIT_CONGE");
        def.setVersion(1);
        def.setName("Circuit Congé");
        def = definitionRepository.saveAndFlush(def);

        WorkflowStep step = new WorkflowStep();
        step.setDefinition(def);
        step.setStepKey("DEPOT");
        step.setType(StepType.START);
        stepRepository.saveAndFlush(step);

        RequestTypeVersion version = new RequestTypeVersion();
        version.setRequestType(type);
        version.setVersion(1);
        version.setFormSchema(schema);
        version.setDefinition(def);
        version.setPublishedAt(Instant.now());
        version = versionRepository.saveAndFlush(version);

        RequiredDocument doc = new RequiredDocument();
        doc.setRequestTypeVersion(version);
        doc.setCode("PIECE_ID");
        doc.setLabel("Pièce d'identité");
        doc.setRequired(true);
        doc.setMimeTypes("application/pdf,image/png");
        doc.setMaxSizeBytes(5242880L);
        requiredDocumentRepository.saveAndFlush(doc);

        // Consultation du catalogue publié
        List<TypeView> catalog = submissionService.publishedTypes();
        assertThat(catalog).anySatisfy(t -> {
            assertThat(t.key()).isEqualTo("CONGE_ANNUEL");
            assertThat(t.category()).isEqualTo("Ressources Humaines");
            assertThat(t.processingDelayDays()).isEqualTo(15);
            assertThat(t.assignedServiceId()).isEqualTo("DRH_BUREAU_CONGES");
            assertThat(t.notes()).contains("15 jours");
        });

        // Consultation du formulaire et pièces requises
        FormView form = submissionService.activeForm("CONGE_ANNUEL");
        assertThat(form.requiredDocuments()).hasSize(1);
        assertThat(form.requiredDocuments().get(0).code()).isEqualTo("PIECE_ID");
        assertThat(form.requiredDocuments().get(0).required()).isTrue();
    }

    @Test
    void submission_shouldEnforceRequiredDocumentsAndGenerateNumberAndDueDate() {
        RequestCategory category = new RequestCategory();
        category.setCode("FIN");
        category.setLabel("Finances");
        category = categoryRepository.saveAndFlush(category);

        RequestType type = new RequestType();
        type.setKey("AVANCE_SALAIRE");
        type.setLabel("Avance sur salaire");
        type.setCategoryEntity(category);
        type.setProcessingDelayDays(10);
        type.setStatus(RequestTypeStatus.PUBLISHED);
        type = typeRepository.saveAndFlush(type);

        FormSchema schema = new FormSchema();
        schema.setJsonSchema(FORM_SCHEMA);
        schemaRepository.saveAndFlush(schema);

        WorkflowDefinition def = new WorkflowDefinition();
        def.setKey("CIRCUIT_AVANCE");
        def.setVersion(1);
        def.setName("Circuit Avance");
        def = definitionRepository.saveAndFlush(def);

        WorkflowStep step = new WorkflowStep();
        step.setDefinition(def);
        step.setStepKey("DEPOT");
        step.setType(StepType.START);
        stepRepository.saveAndFlush(step);

        RequestTypeVersion version = new RequestTypeVersion();
        version.setRequestType(type);
        version.setVersion(1);
        version.setFormSchema(schema);
        version.setDefinition(def);
        version.setPublishedAt(Instant.now());
        version = versionRepository.saveAndFlush(version);

        RequiredDocument doc = new RequiredDocument();
        doc.setRequestTypeVersion(version);
        doc.setCode("BULLETIN_PAIE");
        doc.setLabel("Dernier bulletin de paie");
        doc.setRequired(true);
        requiredDocumentRepository.saveAndFlush(doc);

        // Tentative de soumission sans la pièce requise -> échoue
        assertThatThrownBy(() -> submissionService.submit(
                "AVANCE_SALAIRE", Map.of("motif", "Urgence", "BULLETIN_PAIE", "ref"), "usager-01"))
                .isInstanceOf(FormSchemaValidationException.class)
                .hasMessageContaining("pièces justificatives");

        // Sauvegarde d'un brouillon, dépôt de la pièce requise, puis soumission
        var draft = submissionService.saveDraft("AVANCE_SALAIRE", Map.of("motif", "Urgence", "BULLETIN_PAIE", "ref"), "usager-01");
        
        // Simuler le dépôt de la pièce requise
        attachmentService.store(
                draft.id(),
                "BULLETIN_PAIE",
                "bulletin.pdf",
                "application/pdf",
                new byte[]{1, 2, 3, 4},
                "usager-01");

        SubmissionView submitted = submissionService.submitDraft(draft.id(), "usager-01");

        assertThat(submitted.instanceId()).isNotNull();
        assertThat(submitted.dossierNumber()).isNotBlank();
        assertThat(submitted.dossierNumber()).contains("ACT-");
        assertThat(submitted.dueDate()).isNotNull();

        WorkflowInstance instance = instanceRepository.findById(submitted.instanceId()).orElseThrow();
        assertThat(instance.getDossierNumber()).isEqualTo(submitted.dossierNumber());
        assertThat(instance.getDueDate()).isEqualTo(submitted.dueDate());
    }
}
