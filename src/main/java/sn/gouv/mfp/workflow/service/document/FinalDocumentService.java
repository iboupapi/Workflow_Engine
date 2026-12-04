package sn.gouv.mfp.workflow.service.document;

import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.document.DocumentTemplate;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.RequestSubmission;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.repository.DocumentTemplateRepository;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.WorkflowReadService;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;
import sn.gouv.mfp.workflow.service.attachment.AttachmentStorage;

/**
 * Document final du dossier (FRM-06) : à la clôture (transition vers une étape END), le
 * moteur produit un PDF numéroté, l'enregistre hors base et le rattache au dossier.
 * <p>
 * Le document est produit dans la transaction de clôture ({@link TransactionPhase#BEFORE_COMMIT}) :
 * si la génération échoue, la clôture est annulée plutôt que de laisser un dossier terminé
 * sans document. La génération est idempotente (un seul document par dossier, V17).
 * <p>
 * Aucune signature n'est apposée à ce stade : le PDF porte la mention correspondante
 * (décision produit).
 */
@Service
public class FinalDocumentService {

    private static final Logger log = LoggerFactory.getLogger(FinalDocumentService.class);
    private static final String MIME = "application/pdf";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.FRANCE);
    private static final ZoneId DAKAR = ZoneId.of("Africa/Dakar");

    private final WorkflowInstanceRepository instances;
    private final WorkflowHistoryRepository histories;
    private final RequestSubmissionRepository submissions;
    private final GeneratedDocumentRepository documents;
    private final AttachmentStorage storage;
    private final ActPdfRenderer renderer;
    private final DocxTemplateRenderer templateRenderer;
    private final DocumentNumberGenerator numbers;
    private final DocumentProperties properties;
    private final WorkflowReadService readService;
    private final DocumentTemplateRepository documentTemplates;
    private final PdfStampService stampService;
    private final QRCodeService qrCodeService;

    public FinalDocumentService(
            WorkflowInstanceRepository instances,
            WorkflowHistoryRepository histories,
            RequestSubmissionRepository submissions,
            GeneratedDocumentRepository documents,
            AttachmentStorage storage,
            ActPdfRenderer renderer,
            DocxTemplateRenderer templateRenderer,
            DocumentNumberGenerator numbers,
            DocumentProperties properties,
            WorkflowReadService readService,
            DocumentTemplateRepository documentTemplates,
            PdfStampService stampService,
            QRCodeService qrCodeService) {
        this.instances = instances;
        this.histories = histories;
        this.submissions = submissions;
        this.documents = documents;
        this.storage = storage;
        this.renderer = renderer;
        this.templateRenderer = templateRenderer;
        this.numbers = numbers;
        this.properties = properties;
        this.readService = readService;
        this.documentTemplates = documentTemplates;
        this.stampService = stampService;
        this.qrCodeService = qrCodeService;
    }

    /** Clôture d'un dossier : produit le document final (écoute dans la transaction). */
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onInstanceCompleted(InstanceCompletedEvent event) {
        generate(event.instanceId());
    }

    /**
     * Produit le document final d'un dossier clôturé, une seule fois.
     *
     * @return le document existant ou nouvellement émis ; {@code null} si le dossier n'a
     *         pas de demande associée (dossier ouvert par le moteur seul)
     */
    @Transactional
    public GeneratedDocument generate(UUID instanceId) {
        var existing = documents.findByInstanceId(instanceId);
        if (existing.isPresent()) {
            return existing.get();
        }
        WorkflowInstance instance = instances.findById(instanceId)
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Aucun dossier pour l'id '" + instanceId + "'."));
        // COMPLETED : clôture ordinaire. DELIVRE : projet de lettre délivré (Sprint 6) —
        // le document (la lettre) est produit pendant que l'enfant est encore COMPLETED,
        // puis CLOTURE_PARENT bascule le statut ; l'événement de fin arrive après.
        if (instance.getStatus() != InstanceStatus.COMPLETED
                && instance.getStatus() != InstanceStatus.DELIVRE) {
            throw new WorkflowConflictException("Le dossier " + instanceId + " n'est pas clôturé "
                    + "(statut " + instance.getStatus() + ") : aucun document final à produire.");
        }
        RequestSubmission submission = submissions.findByInstanceId(instanceId).orElse(null);

        // --- Résolution de la configuration du document ---
        // Priorité : bloc document: du circuit (workflow_definition.document_config) >
        // rattachement legacy au request_type_version (E-services).
        Map<String, Object> docConfig = null;
        var definition = instance.getDefinition();
        if (definition != null) {
            docConfig = definition.getDocumentConfig();
        }
        String effectiveNumberPattern = null;
        String effectiveNumberScope = null;
        String effectiveTemplateId = null;
        Map<String, Object> effectiveFieldMapping = docConfig != null ? fieldMappingOf(docConfig.get("fieldMapping")) : null;
        if (docConfig != null) {
            Object patt = docConfig.get("numberPattern");
            if (patt != null) effectiveNumberPattern = String.valueOf(patt).trim();
            Object scop = docConfig.get("numberScope");
            if (scop != null) effectiveNumberScope = String.valueOf(scop).trim();
            Object templ = docConfig.get("templateId");
            if (templ != null) effectiveTemplateId = String.valueOf(templ).trim();
        }

        Instant now = Instant.now();
        Year year = Year.from(now.atZone(DAKAR));
        String scope = instance.getScopeDirection() != null && !instance.getScopeDirection().isBlank()
                ? instance.getScopeDirection()
                : (effectiveNumberScope != null ? effectiveNumberScope : properties.numberScope());
        String bureau = instance.getScopeBureau() != null && !instance.getScopeBureau().isBlank()
                ? instance.getScopeBureau()
                : null;

        // Numéro : priorité à "numeroOfficiel" si déjà généré par l'effet ASSIGN_NUMBER,
        // sinon génération via DocumentNumberGenerator.
        String number = null;
        if (instance.getVariables() != null) {
            Object v = instance.getVariables().get("numeroOfficiel");
            if (v != null && v instanceof String s && !s.isBlank()) {
                number = s;
            }
        }
        if (number == null || number.isBlank()) {
            var version = submission != null ? submission.getRequestTypeVersion() : null;
            String pattern = effectiveNumberPattern != null ? effectiveNumberPattern
                    : (version != null ? version.getDocumentNumberPattern() : null);
            number = numbers.next(scope, bureau, year, pattern != null ? pattern
                    : DocumentNumberGenerator.DEFAULT_PATTERN);
        }

        List<WorkflowHistory> trail = histories.findByInstanceIdOrderByTimestampAsc(instanceId);

        String requestTypeLabel = null;
        Map<String, Object> formData = null;
        if (submission != null) {
            requestTypeLabel = submission.getRequestTypeVersion().getRequestType().getLabel();
            formData = submission.getFormData();
        } else if (definition != null) {
            requestTypeLabel = definition.getKey() + " v" + definition.getVersion();
        }
        if (requestTypeLabel == null) requestTypeLabel = definition != null ? definition.getKey() : "workflow";

        ActDocument document = new ActDocument(
                properties.country(),
                properties.ministry(),
                requestTypeLabel,
                number,
                instanceId.toString(),
                instance.getInitiatorId(),
                definition != null ? definition.getKey() + " v" + definition.getVersion() : "v?",
                DATE.format(now.atZone(DAKAR)),
                fields(formData),
                trail.stream()
                        .map(entry -> entry.getAction() + " : "
                                + (entry.getFromStep() == null ? "—" : entry.getFromStep())
                                + " -> " + (entry.getToStep() == null ? "—" : entry.getToStep())
                                + " (" + entry.getActorId() + ")")
                        .toList(),
                "Document généré électroniquement par le moteur de workflow. "
                        + "Il n'est pas signé à ce stade ; la signature électronique sera "
                        + "ajoutée ultérieurement. Toute vérification d'authenticité se fait "
                        + "auprès du ministère, sur présentation du numéro ci-dessus.");

        byte[] pdf;
        DocumentTemplate template = null;
        if (effectiveTemplateId != null) {
            try {
                template = documentTemplates.findById(java.util.UUID.fromString(effectiveTemplateId)).orElse(null);
            } catch (IllegalArgumentException ignored) {
                template = null;
            }
        }
        if (template == null && submission != null) {
            template = submission.getRequestTypeVersion().getDocumentTemplate();
        }
        if (template != null && template.getContent() != null && template.getContent().length > 0) {
            pdf = templateRenderer.render(
                    template.getContent(),
                    templateValues(submission, instance, number, now, scope, bureau,
                            effectiveFieldMapping != null ? effectiveFieldMapping
                                    : (submission != null
                                            ? submission.getRequestTypeVersion().getDocumentMapping()
                                            : null)));
        } else {
            pdf = renderer.render(document);
        }
        // Application du cachet (BF-33) si configurÃ© et activÃ©
        Object stampRaw = docConfig != null ? docConfig.get("stamp") : null;
        if (stampRaw instanceof Map<?, ?> stampMap) {
            Map<String, Object> stampConfig = new java.util.HashMap<>();
            stampMap.forEach((k, v) -> stampConfig.put(String.valueOf(k), v));
            pdf = stampService.applyStamp(pdf, stampConfig);
        }

        // Génération du code de vérification et application du QR code (Sprint 8)
        String verificationCode = null;
        Object verificationRaw = docConfig != null ? docConfig.get("verification") : null;
        if (verificationRaw instanceof Map<?, ?> verificationMap) {
            Map<String, Object> verificationConfig = new java.util.HashMap<>();
            verificationMap.forEach((k, v) -> verificationConfig.put(String.valueOf(k), v));
            if (Boolean.TRUE.equals(verificationConfig.get("enabled"))) {
                verificationCode = qrCodeService.generateVerificationCode();
                pdf = qrCodeService.applyQRCode(pdf, verificationCode, verificationConfig);
                log.info("QR code de vérification activé pour le dossier {} (code : {})", instanceId, verificationCode);
            }
        }

        String filename = number.replace('/', '-').replaceAll("[^A-Za-z0-9._-]", "-") + ".pdf";
        String storageKey = storage.store(instanceId, filename, pdf);
        GeneratedDocument saved = new GeneratedDocument();
        saved.setInstance(instance);
        saved.setDocumentNumber(number);
        saved.setCodeVerification(verificationCode);
        saved.setFilename(filename);
        saved.setMimeType(MIME);
        saved.setSizeBytes(pdf.length);
        saved.setSha256Hash(sha256(pdf));
        saved.setStorageKey(storageKey);
        saved.setCreatedAt(now);
        saved = documents.save(saved);
        log.info("Dossier {} : document final {} généré ({} octets, sha256={}, verification={}).",
                instanceId, number, pdf.length, saved.getSha256Hash(), verificationCode);
        return saved;
    }

    private Map<String, String> templateValues(
            RequestSubmission submission,
            WorkflowInstance instance,
            String number,
            Instant now,
            String scope,
            String bureau,
            Map<String, Object> fieldMapping) {
        Map<String, String> values = new LinkedHashMap<>();
        Map<String, Object> formData = submission != null ? submission.getFormData() : null;
        if (formData != null) {
            formData.forEach((key, value) -> values.put(key, printable(value)));
        }
        values.put("number", number);
        values.put("date", DATE.format(now.atZone(DAKAR)));
        values.put("instanceId", instance.getId().toString());
        values.put("initiator", instance.getInitiatorId());
        values.put("requestType",
                (submission != null ? submission.getRequestTypeVersion().getRequestType().getLabel()
                        : (instance.getDefinition() != null ? instance.getDefinition().getKey() : "")));
        values.put("direction", scope);
        values.put("bureau", bureau == null ? "" : bureau);
        values.put("workflow", instance.getDefinition() != null
                ? instance.getDefinition().getKey() + " v" + instance.getDefinition().getVersion() : "");
        values.put("country", properties.country());
        values.put("ministry", properties.ministry());

        if (fieldMapping != null) {
            fieldMapping.forEach((placeholder, expression) -> {
                if (placeholder != null && !placeholder.toString().isBlank()) {
                    values.put(placeholder.toString(), resolveTemplateValue(expression, formData, values));
                }
            });
        }
        return values;
    }

    private Map<String, Object> fieldMappingOf(Object raw) {
        if (raw instanceof Map<?, ?> fm) {
            Map<String, Object> out = new HashMap<>();
            fm.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        return null;
    }

    private static String resolveTemplateValue(
            Object expression, Map<String, Object> formData, Map<String, String> values) {
        if (expression == null) {
            return "";
        }
        if (expression instanceof Map<?, ?> map) {
            Object source = map.containsKey("source") ? map.get("source") : map.get("field");
            if (source == null) {
                source = map.get("value");
            }
            return resolveTemplateValue(source, formData, values);
        }
        String token = String.valueOf(expression).trim();
        if (token.startsWith("form:")) {
            return printable(formData == null ? null : formData.get(token.substring("form:".length())));
        }
        if (token.startsWith("system:")) {
            return values.getOrDefault(token.substring("system:".length()), "");
        }
        return values.getOrDefault(token, token);
    }

    /** Documents d'un dossier, sous les règles de visibilité du dossier (404 si invisible). */
    @Transactional(readOnly = true)
    public List<DocumentView> list(UUID instanceId, Viewer viewer) {
        UUID canonicalInstanceId = readService.visibleOrThrow(instanceId, viewer).getId();
        return documents.findByInstanceIdOrderByCreatedAtDesc(canonicalInstanceId).stream()
                .map(FinalDocumentService::view)
                .toList();
    }

    /** Contenu du document, sous les règles de visibilité du dossier. */
    @Transactional(readOnly = true)
    public DocumentDownload download(UUID instanceId, UUID documentId, Viewer viewer) {
        UUID canonicalInstanceId = readService.visibleOrThrow(instanceId, viewer).getId();
        GeneratedDocument document = documents.findById(documentId)
                .filter(candidate -> candidate.getInstance().getId().equals(canonicalInstanceId))
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Aucun document '" + documentId + "' pour le dossier '" + instanceId + "'."));
        return new DocumentDownload(
                document.getFilename(),
                document.getMimeType(),
                document.getSizeBytes(),
                document.getSha256Hash(),
                storage.load(document.getStorageKey()));
    }

    private List<ActDocument.Field> fields(Map<String, Object> formData) {
        List<ActDocument.Field> fields = new ArrayList<>();
        if (formData == null) {
            return fields;
        }
        new LinkedHashMap<>(formData)
                .forEach((key, value) -> fields.add(
                        new ActDocument.Field(humanize(key), printable(value))));
        return fields;
    }

    private static String humanize(String key) {
        String spaced = key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ');
        return spaced.isEmpty()
                ? key
                : spaced.substring(0, 1).toUpperCase(Locale.ROOT) + spaced.substring(1);
    }

    private static String printable(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Map<?, ?> map) {
            List<String> parts = new ArrayList<>();
            map.forEach((key, nested) -> parts.add(humanize(String.valueOf(key))
                    + " : " + printable(nested)));
            return String.join(", ", parts);
        }
        if (value instanceof List<?> list) {
            return String.join(", ", list.stream().map(FinalDocumentService::printable).toList());
        }
        return String.valueOf(value);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible.", e);
        }
    }

    private static DocumentView view(GeneratedDocument document) {
        return new DocumentView(
                document.getId(),
                document.getDocumentNumber(),
                document.getFilename(),
                document.getMimeType(),
                document.getSizeBytes(),
                document.getSha256Hash(),
                document.getCreatedAt());
    }

    /** Métadonnées d'un document émis (le contenu se télécharge par l'identifiant). */
    public record DocumentView(
            UUID id,
            String number,
            String filename,
            String mimeType,
            long sizeBytes,
            String sha256Hash,
            Instant createdAt) {
    }

    /** Contenu du document prêt à être servi. */
    public record DocumentDownload(
            String filename,
            String mimeType,
            long sizeBytes,
            String sha256Hash,
            InputStream content) {
    }
}
