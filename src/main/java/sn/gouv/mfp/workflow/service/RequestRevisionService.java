package sn.gouv.mfp.workflow.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.RequestSubmission;
import sn.gouv.mfp.workflow.domain.request.RequestSubmissionRevision;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.exception.FormSchemaValidationException;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRevisionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;

/**
 * FRM-04 — historique des révisions d'une demande.
 * <p>
 * La saisie d'origine n'est jamais écrasée : la demande soumise est immuable (V14), et
 * chaque ré-soumission du demandeur ajoute une version numérotée dans
 * {@code request_submission_revision} (append-only, V16). La version 1 est la soumission
 * initiale ; la version courante est la plus haute.
 * <p>
 * Une révision valide la saisie contre le formulaire <strong>figé</strong> de la version de
 * type de demande (celui de la soumission, pas la dernière publication), puis réalimente les
 * variables de décision du dossier par la liaison champs → variables (REQ-02) : le circuit
 * reprend avec les données corrigées, sans perdre les variables déjà posées par les agents.
 * <p>
 * Limite assumée : le droit de réviser est celui de l'auteur tant que le dossier est actif
 * (la correction après rejet arrive donc à une étape détenue par l'usager) ; le droit fin par
 * champ et par étape relève de FRM-02, non implémenté à ce stade.
 */
@Service
public class RequestRevisionService {

    private static final Logger log = LoggerFactory.getLogger(RequestRevisionService.class);

    private static final String INITIAL_REASON = "Soumission initiale";

    private final RequestSubmissionRepository submissions;
    private final RequestSubmissionRevisionRepository revisions;
    private final WorkflowInstanceRepository instances;
    private final FormSchemaValidationService schemaValidation;
    private final RequestFieldMappingService fieldMapping;
    private final WorkflowReadService readService;
    private final IdentityPolicy identityPolicy;

    public RequestRevisionService(
            RequestSubmissionRepository submissions,
            RequestSubmissionRevisionRepository revisions,
            WorkflowInstanceRepository instances,
            FormSchemaValidationService schemaValidation,
            RequestFieldMappingService fieldMapping,
            WorkflowReadService readService,
            IdentityPolicy identityPolicy) {
        this.submissions = submissions;
        this.revisions = revisions;
        this.instances = instances;
        this.schemaValidation = schemaValidation;
        this.fieldMapping = fieldMapping;
        this.readService = readService;
        this.identityPolicy = identityPolicy;
    }

    /**
     * Fige la version 1 d'une demande qui vient d'être soumise. Appelé dans la transaction
     * de la soumission : la demande et sa première révision sont créées ensemble.
     */
    @Transactional
    public RevisionView recordInitial(RequestSubmission submission) {
        Optional<RequestSubmissionRevision> existing =
                revisions.findFirstBySubmissionIdOrderByVersionDesc(submission.getId())
                        .filter(latest -> latest.getVersion() == 1);
        if (existing.isPresent()) {
            return view(existing.get(), Map.of());
        }
        RequestSubmissionRevision revision = new RequestSubmissionRevision();
        revision.setSubmission(submission);
        revision.setVersion(1);
        revision.setFormData(new LinkedHashMap<>(submission.getFormData()));
        revision.setSubmittedBy(
                submission.getSubmittedBy() != null ? submission.getSubmittedBy() : "inconnu");
        revision.setReason(INITIAL_REASON);
        revision.setCreatedAt(
                submission.getSubmittedAt() != null ? submission.getSubmittedAt() : Instant.now());
        return view(revisions.save(revision), Map.of());
    }

    /**
     * Enregistre une nouvelle saisie : elle devient la version suivante, la précédente
     * reste intacte.
     *
     * @throws WorkflowNotFoundException     demande inconnue, ou d'un autre demandeur
     *                                       (invisible = 404, aucune fuite d'existence)
     * @throws WorkflowConflictException     brouillon (à modifier, pas à réviser) ou dossier clos
     * @throws FormSchemaValidationException saisie non conforme au formulaire figé
     */
    @Transactional
    public RevisionView revise(
            UUID submissionId, Map<String, Object> formData, String reason, String actor) {
        RequestSubmission submission = submissions
                .findById(submissionId)
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Aucune demande pour l'identifiant '" + submissionId + "'."));
        if (submission.getSubmittedBy() == null
                || !identityPolicy.matches(actor, submission.getSubmittedBy())) {
            throw new WorkflowNotFoundException(
                    "Aucune demande pour l'identifiant '" + submissionId + "'.");
        }
        if (submission.isDraft()) {
            throw new WorkflowConflictException(
                    "La demande '" + submissionId + "' est un brouillon : enregistrez-le, il n'y a "
                            + "pas encore de dossier à réviser.");
        }
        WorkflowInstance instance = submission.getInstance();
        if (instance == null || instance.getStatus() != InstanceStatus.ACTIVE) {
            throw new WorkflowConflictException(
                    "La demande '" + submissionId + "' est close : une révision n'est plus possible.");
        }

        RequestTypeVersion version = submission.getRequestTypeVersion();
        Map<String, Object> data =
                formData == null ? new LinkedHashMap<>() : new LinkedHashMap<>(formData);
        List<String> violations =
                schemaValidation.validateAndCollect(version.getFormSchema(), data);
        if (!violations.isEmpty()) {
            throw new FormSchemaValidationException(
                    "Les données de la révision ne respectent pas le formulaire de la demande.",
                    violations);
        }

        Optional<RequestSubmissionRevision> latest =
                revisions.findFirstBySubmissionIdOrderByVersionDesc(submissionId);
        int nextVersion = latest.map(previous -> previous.getVersion() + 1).orElse(1);
        Map<String, Object> previousData =
                latest.map(RequestSubmissionRevision::getFormData).orElseGet(Map::of);

        RequestSubmissionRevision revision = new RequestSubmissionRevision();
        revision.setSubmission(submission);
        revision.setVersion(nextVersion);
        revision.setFormData(data);
        revision.setSubmittedBy(actor);
        revision.setReason(normaliseReason(reason));
        revision.setCreatedAt(Instant.now());
        revision = revisions.save(revision);

        // Le circuit reprend sur les donnees corrigees : seules les variables issues de la
        // liaison changent, celles posees par les agents (numeroOfficiel, ...) sont conservees.
        Map<String, Object> variables =
                fieldMapping.toWorkflowVariables(version.getFieldMapping(), data);
        if (!variables.isEmpty()) {
            Map<String, Object> merged = new LinkedHashMap<>(instance.getVariables());
            merged.putAll(variables);
            instance.setVariables(merged);
            instances.save(instance);
        }

        log.info("Demande {} : revision v{} enregistree par '{}' ({} variable(s) mise(s) a jour, motif={})",
                submissionId, nextVersion, actor, variables.size(), revision.getReason());
        return view(revision, previousData);
    }

    /** Révisions d'une demande : brouillon de son auteur, sinon dossier lisible (404 sinon). */
    @Transactional(readOnly = true)
    public List<RevisionView> forSubmission(UUID submissionId, Viewer viewer) {
        RequestSubmission submission = submissions
                .findById(submissionId)
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Aucune demande pour l'identifiant '" + submissionId + "'."));
        if (submission.isDraft()) {
            if (viewer == null
                    || viewer.userId() == null
                    || !viewer.userId().equals(submission.getSubmittedBy())) {
                throw new WorkflowNotFoundException(
                        "Aucune demande pour l'identifiant '" + submissionId + "'.");
            }
        } else {
            readService.visibleOrThrow(submission.getInstance().getId(), viewer);
        }
        List<RevisionView> history = new ArrayList<>();
        Map<String, Object> previous = Map.of();
        for (RequestSubmissionRevision revision :
                revisions.findBySubmissionIdOrderByVersionAsc(submissionId)) {
            history.add(view(revision, previous));
            previous = revision.getFormData();
        }
        return List.copyOf(history);
    }

    /**
     * Révisions du dossier qui porte une demande, pour la fiche dossier. Un dossier ouvert
     * par le moteur seul (sans demande) n'en a aucune : liste vide, pas de refus.
     */
    @Transactional(readOnly = true)
    public List<RevisionView> forInstance(UUID instanceId, Viewer viewer) {
        readService.visibleOrThrow(instanceId, viewer);
        return submissions
                .findByInstanceId(instanceId)
                .map(submission -> forSubmission(submission.getId(), viewer))
                .orElseGet(List::of);
    }

    private static String normaliseReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String trimmed = reason.trim();
        return trimmed.length() > 1024 ? trimmed.substring(0, 1024) : trimmed;
    }

    private static RevisionView view(
            RequestSubmissionRevision revision, Map<String, Object> previous) {
        return new RevisionView(
                revision.getId(),
                revision.getSubmission().getId(),
                revision.getVersion(),
                revision.getFormData(),
                revision.getSubmittedBy(),
                revision.getReason(),
                revision.getCreatedAt(),
                changedFields(previous, revision.getFormData()));
    }

    /** Champs dont la valeur diffère de la version précédente (versions 1 : tous). */
    private static List<String> changedFields(
            Map<String, Object> previous, Map<String, Object> current) {
        TreeSet<String> keys = new TreeSet<>();
        keys.addAll(previous.keySet());
        keys.addAll(current.keySet());
        keys.removeIf(key -> Objects.equals(previous.get(key), current.get(key)));
        return List.copyOf(keys);
    }

    /** Révision d'une demande, telle qu'affichée dans l'historique et la fiche dossier. */
    public record RevisionView(
            UUID id,
            UUID submissionId,
            int version,
            Map<String, Object> formData,
            String submittedBy,
            String reason,
            Instant createdAt,
            List<String> changedFields) {
    }
}
