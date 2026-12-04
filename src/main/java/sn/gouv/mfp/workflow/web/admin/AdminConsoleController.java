package sn.gouv.mfp.workflow.web.admin;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.request.RequestCategory;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.domain.request.RequiredDocument;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;
import sn.gouv.mfp.workflow.repository.RequestCategoryRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRevisionRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeVersionRepository;
import sn.gouv.mfp.workflow.repository.RequiredDocumentRepository;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;

/** Endpoints de synthèse et de référentiel de la console réservés aux administrateurs. */
@RestController
@RequestMapping("/api/admin")
public class AdminConsoleController {

    private static final List<InstanceStatus> ACTIVE_STATUSES =
            List.of(InstanceStatus.ACTIVE, InstanceStatus.EN_CIRCUIT, InstanceStatus.LETTRE);
    private final WorkflowDefinitionRepository definitions;
    private final WorkflowInstanceRepository instances;
    private final RequestSubmissionRevisionRepository revisions;
    private final RequestCategoryRepository categories;
    private final RequestTypeVersionRepository versions;
    private final RequiredDocumentRepository documents;
    private final RequestSubmissionRepository submissions;

    public AdminConsoleController(
            WorkflowDefinitionRepository definitions,
            WorkflowInstanceRepository instances,
            RequestSubmissionRevisionRepository revisions,
            RequestCategoryRepository categories,
            RequestTypeVersionRepository versions,
            RequiredDocumentRepository documents,
            RequestSubmissionRepository submissions) {
        this.definitions = definitions;
        this.instances = instances;
        this.revisions = revisions;
        this.categories = categories;
        this.versions = versions;
        this.documents = documents;
        this.submissions = submissions;
    }

    @GetMapping("/dashboard")
    public DashboardView dashboard() {
        return new DashboardView(
                definitions.findLatestVersionPerKey().size(),
                instances.countByStatusIn(ACTIVE_STATUSES),
                revisions.count(),
                null,
                "Non mesuré : les tentatives de transition refusées ne sont pas conservées dans l’audit.");
    }

    @GetMapping("/categories")
    public List<CategoryView> categories() {
        return categories.findAll().stream()
                .sorted((a, b) -> a.getLabel().compareToIgnoreCase(b.getLabel()))
                .map(AdminConsoleController::categoryView)
                .toList();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryView createCategory(@RequestBody CategoryRequest request) {
        String code = required(request.code(), "Le code de catégorie est obligatoire.")
                .toUpperCase(Locale.ROOT);
        validateCode(code);
        if (categories.findByCode(code).isPresent()) {
            throw new WorkflowConflictException("Le code de catégorie existe déjà : " + code);
        }
        RequestCategory category = new RequestCategory();
        category.setCode(code);
        category.setLabel(required(request.label(), "Le libellé de catégorie est obligatoire."));
        category.setDescription(blankToNull(request.description()));
        return categoryView(categories.saveAndFlush(category));
    }

    @PatchMapping("/categories/{id}")
    public CategoryView updateCategory(@PathVariable UUID id, @RequestBody CategoryRequest request) {
        RequestCategory category = categories.findById(id)
                .orElseThrow(() -> new WorkflowNotFoundException("Catégorie inconnue : " + id));
        String code = required(request.code(), "Le code de catégorie est obligatoire.")
                .toUpperCase(Locale.ROOT);
        validateCode(code);
        categories.findByCode(code).filter(existing -> !existing.getId().equals(id)).ifPresent(existing -> {
            throw new WorkflowConflictException("Le code de catégorie existe déjà : " + code);
        });
        category.setCode(code);
        category.setLabel(required(request.label(), "Le libellé de catégorie est obligatoire."));
        category.setDescription(blankToNull(request.description()));
        return categoryView(categories.saveAndFlush(category));
    }

    @GetMapping("/request-types/{typeId}/required-documents")
    @Transactional(readOnly = true)
    public List<RequiredDocumentView> requiredDocuments(@PathVariable UUID typeId) {
        RequestTypeVersion version = latestVersion(typeId);
        return version == null ? List.of() : documents.findByRequestTypeVersionId(version.getId())
                .stream().map(AdminConsoleController::documentView).toList();
    }

    @PostMapping("/request-types/{typeId}/required-documents")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public RequiredDocumentView createRequiredDocument(
            @PathVariable UUID typeId, @RequestBody RequiredDocumentRequest request) {
        RequestTypeVersion version = requireLatestVersion(typeId);
        ensureNoSubmissions(version);
        RequiredDocument document = new RequiredDocument();
        document.setRequestTypeVersion(version);
        apply(document, request);
        return documentView(documents.saveAndFlush(document));
    }

    @PatchMapping("/request-types/{typeId}/required-documents/{documentId}")
    @Transactional
    public RequiredDocumentView updateRequiredDocument(
            @PathVariable UUID typeId, @PathVariable UUID documentId,
            @RequestBody RequiredDocumentRequest request) {
        RequestTypeVersion version = requireLatestVersion(typeId);
        ensureNoSubmissions(version);
        RequiredDocument document = documents.findById(documentId)
                .filter(item -> item.getRequestTypeVersion().getId().equals(version.getId()))
                .orElseThrow(() -> new WorkflowNotFoundException("Pièce requise inconnue : " + documentId));
        apply(document, request);
        return documentView(documents.saveAndFlush(document));
    }

    @DeleteMapping("/request-types/{typeId}/required-documents/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deleteRequiredDocument(@PathVariable UUID typeId, @PathVariable UUID documentId) {
        RequestTypeVersion version = requireLatestVersion(typeId);
        ensureNoSubmissions(version);
        RequiredDocument document = documents.findById(documentId)
                .filter(item -> item.getRequestTypeVersion().getId().equals(version.getId()))
                .orElseThrow(() -> new WorkflowNotFoundException("Pièce requise inconnue : " + documentId));
        documents.delete(document);
    }

    private RequestTypeVersion latestVersion(UUID typeId) {
        return versions.findFirstByRequestTypeIdOrderByVersionDesc(typeId).orElse(null);
    }

    private RequestTypeVersion requireLatestVersion(UUID typeId) {
        RequestTypeVersion version = latestVersion(typeId);
        if (version == null) {
            throw new WorkflowConflictException("Publiez une version du type avant de configurer ses pièces.");
        }
        return version;
    }

    private void ensureNoSubmissions(RequestTypeVersion version) {
        if (submissions.existsByRequestTypeVersionId(version.getId())) {
            throw new WorkflowConflictException(
                    "Les pièces d’une version ayant des dossiers sont figées ; publiez une nouvelle version.");
        }
    }

    private static void apply(RequiredDocument document, RequiredDocumentRequest request) {
        String code = required(request.code(), "Le code de pièce est obligatoire.")
                .toUpperCase(Locale.ROOT);
        validateCode(code);
        document.setCode(code);
        document.setLabel(required(request.label(), "Le libellé de pièce est obligatoire."));
        document.setRequired(request.required());
        List<String> mimeTypes = request.mimeTypes() == null ? List.of() : request.mimeTypes().stream()
                .filter(value -> value != null && !value.isBlank()).map(String::trim).distinct().toList();
        String joinedMimeTypes = mimeTypes.isEmpty() ? null : String.join(",", mimeTypes);
        if (joinedMimeTypes != null && joinedMimeTypes.length() > 255) {
            throw new WorkflowValidationException("La liste des types MIME dépasse 255 caractères.");
        }
        document.setMimeTypes(joinedMimeTypes);
        if (request.maxSizeBytes() != null && request.maxSizeBytes() <= 0) {
            throw new WorkflowValidationException("La taille maximale doit être positive.");
        }
        document.setMaxSizeBytes(request.maxSizeBytes());
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new WorkflowValidationException(message);
        return value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void validateCode(String code) {
        if (!code.matches("[A-Z][A-Z0-9_]{1,63}")) {
            throw new WorkflowValidationException(
                    "Code invalide : utilisez 2 à 64 lettres majuscules, chiffres ou soulignés.");
        }
    }

    private static CategoryView categoryView(RequestCategory category) {
        return new CategoryView(category.getId(), category.getCode(), category.getLabel(), category.getDescription());
    }

    private static RequiredDocumentView documentView(RequiredDocument document) {
        return new RequiredDocumentView(document.getId(), document.getCode(), document.getLabel(),
                document.isRequired(), document.getMimeTypes() == null || document.getMimeTypes().isBlank()
                        ? List.of() : List.of(document.getMimeTypes().split(",")), document.getMaxSizeBytes());
    }

    public record DashboardView(int publishedWorkflowCount, long activeInstanceCount, long revisionCount,
            Double transitionSuccessRate, String transitionSuccessRateNote) {}
    public record CategoryRequest(String code, String label, String description) {}
    public record CategoryView(UUID id, String code, String label, String description) {}
    public record RequiredDocumentRequest(String code, String label, boolean required,
            List<String> mimeTypes, Long maxSizeBytes) {}
    public record RequiredDocumentView(UUID id, String code, String label, boolean required,
            List<String> mimeTypes, Long maxSizeBytes) {}
}
