package sn.gouv.mfp.workflow.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.RequiredDocument;
import sn.gouv.mfp.workflow.domain.request.RequestAttachment;
import sn.gouv.mfp.workflow.domain.request.RequestSubmission;
import sn.gouv.mfp.workflow.domain.request.RequestSubmissionStatus;
import sn.gouv.mfp.workflow.domain.request.RequestType;
import sn.gouv.mfp.workflow.domain.request.RequestTypeStatus;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.exception.FormSchemaValidationException;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowForbiddenException;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.repository.RequestAttachmentRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeVersionRepository;
import sn.gouv.mfp.workflow.repository.RequiredDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;
import sn.gouv.mfp.workflow.repository.WorkflowTransitionRepository;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.service.document.DocumentNumberGenerator;

/**
 * REQ-01 / REQ-03 — soumission des demandes des usagers.
 */
@Service
public class RequestSubmissionService {

    private static final Logger log = LoggerFactory.getLogger(RequestSubmissionService.class);

    private final RequestTypeRepository requestTypes;
    private final RequestTypeVersionRepository versions;
    private final RequestSubmissionRepository submissions;
    private final FormSchemaValidationService schemaValidation;
    private final RequestFieldMappingService fieldMapping;
    private final WorkflowExecutionService executionService;
    private final RequestRevisionService revisions;
    private final RequiredDocumentRepository requiredDocuments;
    private final RequestAttachmentRepository attachmentRepository;
    private final DocumentNumberGenerator documentNumberGenerator;
    private final WorkflowStepRepository stepsRepository;
    private final WorkflowTransitionRepository transitionsRepository;

    public RequestSubmissionService(
            RequestTypeRepository requestTypes,
            RequestTypeVersionRepository versions,
            RequestSubmissionRepository submissions,
            FormSchemaValidationService schemaValidation,
            RequestFieldMappingService fieldMapping,
            WorkflowExecutionService executionService,
            RequestRevisionService revisions,
            RequiredDocumentRepository requiredDocuments,
            RequestAttachmentRepository attachmentRepository,
            DocumentNumberGenerator documentNumberGenerator,
            WorkflowStepRepository stepsRepository,
            WorkflowTransitionRepository transitionsRepository) {
        this.requestTypes = requestTypes;
        this.versions = versions;
        this.submissions = submissions;
        this.schemaValidation = schemaValidation;
        this.fieldMapping = fieldMapping;
        this.executionService = executionService;
        this.revisions = revisions;
        this.requiredDocuments = requiredDocuments;
        this.attachmentRepository = attachmentRepository;
        this.documentNumberGenerator = documentNumberGenerator;
        this.stepsRepository = stepsRepository;
        this.transitionsRepository = transitionsRepository;
    }

    /** Catalogue proposé à l'usager : types de demande publiés, triés par libellé (REQ-01 / Sprint 7). */
    @Transactional(readOnly = true)
    public List<TypeView> publishedTypes() {
        return publishedTypes(null, null);
    }

    @Transactional(readOnly = true)
    public List<TypeView> publishedTypes(String app, String service) {
        List<RequestType> types;
        if (app != null && !app.isBlank() && service != null && !service.isBlank()) {
            types = requestTypes.findByStatusAndOwnerAppAndServiceCode(RequestTypeStatus.PUBLISHED, app.trim(), service.trim());
        } else if (app != null && !app.isBlank()) {
            types = requestTypes.findByStatusAndOwnerApp(RequestTypeStatus.PUBLISHED, app.trim());
        } else if (service != null && !service.isBlank()) {
            types = requestTypes.findByStatusAndServiceCode(RequestTypeStatus.PUBLISHED, service.trim());
        } else {
            types = requestTypes.findByStatusOrderByLabelAsc(RequestTypeStatus.PUBLISHED);
        }
        return types.stream()
                .map(type -> new TypeView(
                        type.getId(),
                        type.getKey(),
                        type.getLabel(),
                        type.getCategoryEntity() != null ? type.getCategoryEntity().getLabel() : type.getCategory(),
                        type.getProcessingDelayDays(),
                        type.getAssignedServiceId(),
                        type.getNotes()))
                .toList();
    }

    /**
     * Formulaire de la version publiée en vigueur d'un type de demande, incluant les pièces requises (Sprint 7).
     */
    @Transactional(readOnly = true)
    public FormView activeForm(String typeKey) {
        RequestTypeVersion version = activeVersion(typeKey);
        RequestType type = version.getRequestType();
        List<RequiredDocumentView> reqDocs = requiredDocuments.findByRequestTypeVersionId(version.getId()).stream()
                .map(d -> new RequiredDocumentView(
                        d.getCode(),
                        d.getLabel(),
                        d.isRequired(),
                        d.getMimeTypes(),
                        d.getMaxSizeBytes()))
                .toList();

        return new FormView(
                type.getKey(),
                type.getLabel(),
                version.getVersion(),
                version.getFormSchema().getJsonSchema(),
                version.getFormSchema().getUiSchema(),
                reqDocs);
    }

    @Transactional
    public SubmissionView saveDraft(String typeKey, Map<String, Object> formData, String author) {
        RequestTypeVersion version = activeVersion(typeKey);
        Map<String, Object> data = copy(formData);

        RequestSubmission draft = submissions
                .findFirstBySubmittedByAndStatusAndRequestTypeVersionIdOrderByCreatedAtDesc(
                        author, RequestSubmissionStatus.DRAFT, version.getId())
                .orElseGet(RequestSubmission::new);
        boolean created = draft.getId() == null;
        draft.setRequestTypeVersion(version);
        draft.setFormData(data);
        draft.setSubmittedBy(author);
        draft = submissions.save(draft);

        log.info("Brouillon {} {} par '{}' sur '{}' v{}",
                draft.getId(), created ? "enregistré" : "mis à jour", author, typeKey, version.getVersion());
        return view(draft);
    }

    @Transactional(readOnly = true)
    public List<SubmissionView> drafts(String author) {
        return submissions
                .findBySubmittedByAndStatusOrderByCreatedAtDesc(author, RequestSubmissionStatus.DRAFT)
                .stream()
                .map(this::view)
                .toList();
    }

    @Transactional(readOnly = true)
    public DraftView draft(UUID draftId, String author) {
        RequestSubmission draft = readableDraft(draftId, author);
        RequestTypeVersion version = draft.getRequestTypeVersion();
        return new DraftView(
                draft.getId(),
                version.getRequestType().getKey(),
                version.getVersion(),
                draft.getFormData(),
                draft.getCreatedAt());
    }

    @Transactional
    public SubmissionView submit(String typeKey, Map<String, Object> formData, String author) {
        RequestTypeVersion version = activeVersion(typeKey);
        Map<String, Object> data = copy(formData);

        // Validation du schéma en premier (sans persister)
        List<String> violations =
                schemaValidation.validateAndCollect(version.getFormSchema(), data);
        if (!violations.isEmpty()) {
            throw new FormSchemaValidationException(
                    "Les données de la demande ne respectent pas le formulaire publié.", violations);
        }

        WorkflowInstance instance = startInstance(version, data, author);

        RequestSubmission submission = new RequestSubmission();
        submission.setRequestTypeVersion(version);
        submission.setFormData(data);
        submission.setSubmittedBy(author);
        submission.setInstance(instance);
        submission.setSubmittedAt(Instant.now());
        submission.setStatus(RequestSubmissionStatus.SUBMITTED);
        submission = submissions.save(submission);

        validateRequiredDocuments(version, submission.getId());

        revisions.recordInitial(submission);

        log.info("Demande {} soumise par '{}' sur '{}' v{} (dossier {}, num {})",
                submission.getId(), author, typeKey, version.getVersion(), instance.getId(), instance.getDossierNumber());
        return view(submission);
    }

    @Transactional
    public SubmissionView submitDraft(UUID draftId, String author) {
        RequestSubmission draft = readableDraft(draftId, author);
        
        List<String> violations =
                schemaValidation.validateAndCollect(draft.getRequestTypeVersion().getFormSchema(), draft.getFormData());
        if (!violations.isEmpty()) {
            throw new FormSchemaValidationException(
                    "Les données de la demande ne respectent pas le formulaire publié.", violations);
        }

        validateRequiredDocuments(draft.getRequestTypeVersion(), draft.getId());

        WorkflowInstance instance = startInstance(draft.getRequestTypeVersion(), draft.getFormData(), author);
        draft.setInstance(instance);
        draft.setSubmittedAt(Instant.now());
        draft.setStatus(RequestSubmissionStatus.SUBMITTED);
        submissions.save(draft);
        revisions.recordInitial(draft);

        log.info("Brouillon {} soumis par '{}' (dossier {}, num {})",
                draft.getId(), author, instance.getId(), instance.getDossierNumber());
        return view(draft);
    }

    private void validateRequiredDocuments(RequestTypeVersion version, UUID submissionId) {
        List<RequiredDocument> requiredDocs = requiredDocuments.findByRequestTypeVersionId(version.getId());
        if (requiredDocs.isEmpty()) {
            return;
        }
        List<RequestAttachment> attachments = attachmentRepository.findBySubmissionIdOrderByCreatedAtAsc(submissionId);
        List<String> missing = new ArrayList<>();
        for (RequiredDocument doc : requiredDocs) {
            if (doc.isRequired()) {
                boolean found = attachments.stream()
                        .anyMatch(a -> doc.getCode().equalsIgnoreCase(a.getFieldPath())
                                    || (a.getFilename() != null && a.getFilename().toLowerCase(Locale.ROOT).contains(doc.getCode().toLowerCase(Locale.ROOT))));
                if (!found) {
                    missing.add("Pièce justificative obligatoire manquante : " + doc.getLabel() + " (" + doc.getCode() + ")");
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new FormSchemaValidationException("Validation des pièces justificatives requises échouée.", missing);
        }
    }

    private RequestSubmission readableDraft(UUID draftId, String author) {
        RequestSubmission draft = submissions
                .findById(draftId)
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Aucune saisie de demande pour l'identifiant '" + draftId + "'."));
        if (!draft.isDraft()) {
            throw new WorkflowConflictException(
                    "La demande '" + draftId + "' a déjà été soumise le " + draft.getSubmittedAt() + ".");
        }
        if (draft.getSubmittedBy() != null && !draft.getSubmittedBy().equals(author)) {
            throw new WorkflowForbiddenException(
                    "Un brouillon n'est consultable et soumis que par son auteur.");
        }
        return draft;
    }

    private WorkflowInstance startInstance(
            RequestTypeVersion version, Map<String, Object> formData, String author) {
        Map<String, Object> variables =
                fieldMapping.toWorkflowVariables(version.getFieldMapping(), formData);
        RequestType type = version.getRequestType();

        WorkflowInstance instance = executionService.startWorkflow(
                version.getDefinition().getKey(),
                author,
                variables,
                null,
                type.getDirection(),
                type.getBureau());

        // Sprint 7 : Numérotation automatique du dossier au dépôt
        String scope = type.getDirection() != null ? type.getDirection() : "GENERAL";
        String pattern = version.getDocumentNumberPattern() != null ? version.getDocumentNumberPattern() : DocumentNumberGenerator.DEFAULT_PATTERN;
        String dossierNumber = documentNumberGenerator.next(scope, type.getBureau(), java.time.Year.now(), pattern);
        instance.setDossierNumber(dossierNumber);

        // Sprint 7 : Calcul de la date d'échéance à partir du délai de traitement
        if (type.getProcessingDelayDays() != null && type.getProcessingDelayDays() > 0) {
            Instant dueDate = Instant.now().plus(java.time.Duration.ofDays(type.getProcessingDelayDays()));
            instance.setDueDate(dueDate);
        }

        // Franchissement automatique de l'étape START vers la première étape de traitement (TASK)
        try {
            var startStep = stepsRepository.findByDefinitionIdAndStepKey(
                    instance.getDefinition().getId(), instance.getCurrentStepKey());
            if (startStep.isPresent()) {
                var outgoing = transitionsRepository.findBySourceStepId(startStep.get().getId());
                if (!outgoing.isEmpty()) {
                    var transition = outgoing.get(0);
                    instance = executionService.executeTransition(
                            instance.getId(),
                            transition.getAction(),
                            author,
                            null,
                            null
                    );
                }
            }
        } catch (Exception e) {
            log.warn("Auto-transition depuis l'étape START impossible pour le dossier {} : {}", instance.getId(), e.getMessage());
        }

        return instance;
    }

    private RequestTypeVersion activeVersion(String typeKey) {
        if (typeKey == null || typeKey.isBlank()) {
            throw new WorkflowValidationException("Le type de demande est obligatoire.");
        }
        return versions
                .findFirstByRequestTypeKeyAndRequestTypeStatusAndPublishedAtIsNotNullOrderByVersionDesc(
                        typeKey, RequestTypeStatus.PUBLISHED)
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Aucun formulaire publié pour le type de demande '" + typeKey + "'."));
    }

    private SubmissionView view(RequestSubmission submission) {
        RequestTypeVersion version = submission.getRequestTypeVersion();
        return new SubmissionView(
                submission.getId(),
                version.getRequestType().getKey(),
                version.getVersion(),
                submission.getStatus(),
                submission.getInstance() != null ? submission.getInstance().getId() : null,
                submission.getInstance() != null ? submission.getInstance().getDossierNumber() : null,
                submission.getInstance() != null ? submission.getInstance().getDueDate() : null,
                submission.getCreatedAt(),
                submission.getSubmittedAt());
    }

    private static Map<String, Object> copy(Map<String, Object> formData) {
        return formData == null ? new LinkedHashMap<>() : new LinkedHashMap<>(formData);
    }

    /** Type de demande proposé à l'usager (catalogue, REQ-01 / Sprint 7). */
    public record TypeView(
            UUID id,
            String key,
            String label,
            String category,
            Integer processingDelayDays,
            String assignedServiceId,
            String notes) {
        public TypeView(UUID id, String key, String label, String category) {
            this(id, key, label, category, null, null, null);
        }
    }

    /** Formulaire servi à l'usager : schéma de validation, présentation et pièces requises (Sprint 7). */
    public record FormView(
            String typeKey,
            String label,
            int version,
            Map<String, Object> schema,
            Map<String, Object> uiSchema,
            List<RequiredDocumentView> requiredDocuments) {
        public FormView(
                String typeKey,
                String label,
                int version,
                Map<String, Object> schema,
                Map<String, Object> uiSchema) {
            this(typeKey, label, version, schema, uiSchema, List.of());
        }
    }

    /** Pièce requise dans le formulaire (Sprint 7). */
    public record RequiredDocumentView(
            String code,
            String label,
            boolean required,
            String mimeTypes,
            Long maxSizeBytes) {
    }

    /** Demande telle que suivie par le demandeur (brouillon ou soumission). */
    public record SubmissionView(
            UUID id,
            String typeKey,
            int version,
            RequestSubmissionStatus status,
            UUID instanceId,
            String dossierNumber,
            Instant dueDate,
            Instant createdAt,
            Instant submittedAt) {
        public SubmissionView(
                UUID id,
                String typeKey,
                int version,
                RequestSubmissionStatus status,
                UUID instanceId,
                Instant createdAt,
                Instant submittedAt) {
            this(id, typeKey, version, status, instanceId, null, null, createdAt, submittedAt);
        }
    }

    /** Brouillon complet : la saisie enregistrée, pour la reprendre dans le formulaire. */
    public record DraftView(
            UUID id,
            String typeKey,
            int version,
            Map<String, Object> formData,
            Instant createdAt) {
    }
}
