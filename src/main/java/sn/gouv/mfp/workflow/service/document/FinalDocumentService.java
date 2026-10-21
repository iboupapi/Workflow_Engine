package sn.gouv.mfp.workflow.service.document;

import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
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
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.RequestSubmission;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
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
    private final DocumentNumberGenerator numbers;
    private final DocumentProperties properties;
    private final WorkflowReadService readService;

    public FinalDocumentService(
            WorkflowInstanceRepository instances,
            WorkflowHistoryRepository histories,
            RequestSubmissionRepository submissions,
            GeneratedDocumentRepository documents,
            AttachmentStorage storage,
            ActPdfRenderer renderer,
            DocumentNumberGenerator numbers,
            DocumentProperties properties,
            WorkflowReadService readService) {
        this.instances = instances;
        this.histories = histories;
        this.submissions = submissions;
        this.documents = documents;
        this.storage = storage;
        this.renderer = renderer;
        this.numbers = numbers;
        this.properties = properties;
        this.readService = readService;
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
        if (instance.getStatus() != InstanceStatus.COMPLETED) {
            throw new WorkflowConflictException("Le dossier " + instanceId + " n'est pas clôturé "
                    + "(statut " + instance.getStatus() + ") : aucun document final à produire.");
        }
        RequestSubmission submission = submissions.findByInstanceId(instanceId).orElse(null);
        if (submission == null) {
            log.info("Dossier {} clôturé sans demande associée : aucun document final généré.",
                    instanceId);
            return null;
        }

        Instant now = Instant.now();
        Year year = Year.from(now.atZone(DAKAR));
        String scope = instance.getScopeDirection() != null && !instance.getScopeDirection().isBlank()
                ? instance.getScopeDirection()
                : properties.numberScope();
        String number = numbers.next(scope, year);
        List<WorkflowHistory> trail = histories.findByInstanceIdOrderByTimestampAsc(instanceId);

        ActDocument document = new ActDocument(
                properties.country(),
                properties.ministry(),
                submission.getRequestTypeVersion().getRequestType().getLabel(),
                number,
                instanceId.toString(),
                instance.getInitiatorId(),
                instance.getDefinition().getKey() + " v" + instance.getDefinition().getVersion(),
                DATE.format(now.atZone(DAKAR)),
                fields(submission.getFormData()),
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

        byte[] pdf = renderer.render(document);
        String filename = number + ".pdf";
        String storageKey = storage.store(instanceId, filename, pdf);
        GeneratedDocument saved = new GeneratedDocument();
        saved.setInstance(instance);
        saved.setDocumentNumber(number);
        saved.setFilename(filename);
        saved.setMimeType(MIME);
        saved.setSizeBytes(pdf.length);
        saved.setSha256Hash(sha256(pdf));
        saved.setStorageKey(storageKey);
        saved.setCreatedAt(now);
        saved = documents.save(saved);
        log.info("Dossier {} : document final {} généré ({} octets, sha256={}).",
                instanceId, number, pdf.length, saved.getSha256Hash());
        return saved;
    }

    /** Documents d'un dossier, sous les règles de visibilité du dossier (404 si invisible). */
    @Transactional(readOnly = true)
    public List<DocumentView> list(UUID instanceId, Viewer viewer) {
        readService.visibleOrThrow(instanceId, viewer);
        return documents.findByInstanceIdOrderByCreatedAtDesc(instanceId).stream()
                .map(FinalDocumentService::view)
                .toList();
    }

    /** Contenu du document, sous les règles de visibilité du dossier. */
    @Transactional(readOnly = true)
    public DocumentDownload download(UUID instanceId, UUID documentId, Viewer viewer) {
        readService.visibleOrThrow(instanceId, viewer);
        GeneratedDocument document = documents.findById(documentId)
                .filter(candidate -> candidate.getInstance().getId().equals(instanceId))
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
