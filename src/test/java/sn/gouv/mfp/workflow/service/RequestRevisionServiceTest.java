package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.definition.StepType;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.FormSchema;
import sn.gouv.mfp.workflow.domain.request.RequestSubmission;
import sn.gouv.mfp.workflow.domain.request.RequestSubmissionRevision;
import sn.gouv.mfp.workflow.domain.request.RequestType;
import sn.gouv.mfp.workflow.domain.request.RequestTypeStatus;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.exception.FormSchemaValidationException;
import sn.gouv.mfp.workflow.exception.WorkflowConflictException;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.repository.FormSchemaRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRepository;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRevisionRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeVersionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;
import sn.gouv.mfp.workflow.service.RequestRevisionService.RevisionView;
import sn.gouv.mfp.workflow.service.RequestSubmissionService.SubmissionView;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;

/**
 * FRM-04 — historique des révisions : version 1 figée à la soumission, versions suivantes
 * ajoutées sans écrasement, mise à jour des variables du dossier, refus des saisies
 * invalides et des dossiers clos, et scellement en base.
 */
@SpringBootTest
class RequestRevisionServiceTest {

    private static final String AUTHOR = "test:usager-1";
    private static final String OTHER = "test:usager-2";

    private static final Map<String, Object> FORM_SCHEMA = Map.of(
            "$schema", "https://json-schema.org/draft/2020-12/schema",
            "type", "object",
            "properties", Map.of(
                    "nom", Map.of("type", "string"),
                    "motif", Map.of("type", "string")),
            "required", List.of("nom"),
            "additionalProperties", false);

    @Autowired
    private RequestRevisionService revisions;

    @Autowired
    private RequestSubmissionService submissionsService;

    @Autowired
    private RequestSubmissionRevisionRepository revisionRows;

    @Autowired
    private RequestSubmissionRepository submissions;

    @Autowired
    private RequestTypeRepository requestTypes;

    @Autowired
    private RequestTypeVersionRepository versions;

    @Autowired
    private FormSchemaRepository formSchemas;

    @Autowired
    private WorkflowDefinitionRepository definitions;

    @Autowired
    private WorkflowStepRepository steps;

    @Autowired
    private WorkflowInstanceRepository instances;

    @Test
    @Transactional
    void submit_shouldRecordTheInitialRevision() {
        SubmissionView submitted = givenSubmission();

        List<RevisionView> history =
                revisions.forSubmission(submitted.id(), new Viewer(AUTHOR, Set.of(), false));

        assertThat(history).hasSize(1);
        RevisionView initial = history.getFirst();
        assertThat(initial.version()).isEqualTo(1);
        assertThat(initial.reason()).isEqualTo("Soumission initiale");
        assertThat(initial.submittedBy()).isEqualTo(AUTHOR);
        assertThat(initial.formData()).containsEntry("nom", "Awa");
        assertThat(initial.changedFields()).containsExactly("motif", "nom");
    }

    @Test
    @Transactional
    void revise_shouldAppendAVersionWithoutTouchingThePreviousOne() {
        SubmissionView submitted = givenSubmission();
        UUID instanceId = submitted.instanceId();

        RevisionView second = revisions.revise(
                submitted.id(),
                map("nom", "Awa Diop", "motif", "Congé"),
                "Correction demandée",
                AUTHOR);

        assertThat(second.version()).isEqualTo(2);
        assertThat(second.changedFields()).containsExactly("nom");
        assertThat(second.reason()).isEqualTo("Correction demandée");

        List<RevisionView> history =
                revisions.forSubmission(submitted.id(), new Viewer(AUTHOR, Set.of(), false));
        assertThat(history).extracting(RevisionView::version).containsExactly(1, 2);
        assertThat(history.getFirst().formData()).containsEntry("nom", "Awa");
        assertThat(history.getLast().formData()).containsEntry("nom", "Awa Diop");

        // La demande soumise (version 1) reste intacte.
        RequestSubmission stored = submissions.findById(submitted.id()).orElseThrow();
        assertThat(stored.getFormData()).containsEntry("nom", "Awa");

        // Les variables de décision suivent la dernière révision.
        WorkflowInstance instance = instances.findById(instanceId).orElseThrow();
        assertThat(instance.getVariables()).containsEntry("nomVariable", "Awa Diop");
    }

    @Test
    @Transactional
    void revise_shouldRefuseAnotherAuthor() {
        SubmissionView submitted = givenSubmission();

        assertThatThrownBy(() -> revisions.revise(
                        submitted.id(), map("nom", "Awa Diop"), null, OTHER))
                .isInstanceOf(WorkflowNotFoundException.class);
        assertThat(revisionRows.findBySubmissionIdOrderByVersionAsc(submitted.id())).hasSize(1);
    }

    @Test
    @Transactional
    void revise_shouldRefuseAClosedDossier() {
        SubmissionView submitted = givenSubmission();
        WorkflowInstance instance = instances.findById(submitted.instanceId()).orElseThrow();
        instance.setStatus(InstanceStatus.COMPLETED);
        instances.saveAndFlush(instance);

        assertThatThrownBy(() -> revisions.revise(
                        submitted.id(), map("nom", "Awa Diop"), null, AUTHOR))
                .isInstanceOf(WorkflowConflictException.class);
    }

    @Test
    @Transactional
    void revise_shouldRefuseInvalidDataWithoutAppending() {
        SubmissionView submitted = givenSubmission();

        assertThatThrownBy(() -> revisions.revise(
                        submitted.id(), map("motif", "sans nom"), null, AUTHOR))
                .isInstanceOf(FormSchemaValidationException.class);
        assertThat(revisionRows.findBySubmissionIdOrderByVersionAsc(submitted.id())).hasSize(1);
    }

    @Test
    @Transactional
    void forSubmission_shouldHideRevisionsFromAStranger() {
        SubmissionView submitted = givenSubmission();

        assertThatThrownBy(() -> revisions.forSubmission(
                        submitted.id(), new Viewer(OTHER, Set.of("CITOYEN"), false)))
                .isInstanceOf(WorkflowNotFoundException.class);
    }

    @Test
    @Transactional
    void revisions_shouldBeSealedInDatabase() {
        SubmissionView submitted = givenSubmission();
        RequestSubmissionRevision first =
                revisionRows.findBySubmissionIdOrderByVersionAsc(submitted.id()).getFirst();
        first.setFormData(new LinkedHashMap<>(map("nom", "Awa", "motif", "réécrit")));

        // Double scellement : le compte applicatif n'a pas le droit UPDATE (V16), et le
        // déclencheur refuserait la réécriture s'il l'avait.
        assertThatThrownBy(() -> revisionRows.saveAndFlush(first))
                .isInstanceOf(DataAccessException.class);
    }

    // --- Aides ---

    /** Demande soumise avec liaison nom -> nomVariable (circuit minimal à une étape START). */
    private SubmissionView givenSubmission() {
        RequestTypeVersion version = givenPublishedVersion(Map.of("nom", "nomVariable"));
        return submissionsService.submit(
                version.getRequestType().getKey(),
                map("nom", "Awa", "motif", "Congé"),
                AUTHOR);
    }

    private RequestTypeVersion givenPublishedVersion(Map<String, Object> fieldMapping) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        RequestType type = new RequestType();
        type.setKey("REVISION_" + suffix);
        type.setLabel("Demande " + suffix);
        type.setCategory("ETAT_CIVIL");
        type.setStatus(RequestTypeStatus.PUBLISHED);
        type = requestTypes.saveAndFlush(type);

        FormSchema schema = new FormSchema();
        schema.setJsonSchema(FORM_SCHEMA);
        formSchemas.saveAndFlush(schema);

        WorkflowDefinition definition = new WorkflowDefinition();
        definition.setKey("REVISION_CIRCUIT_" + suffix);
        definition.setVersion(1);
        definition.setName("Circuit " + suffix);
        definition = definitions.saveAndFlush(definition);
        WorkflowStep start = new WorkflowStep();
        start.setDefinition(definition);
        start.setStepKey("DEPOT");
        start.setType(StepType.START);
        steps.saveAndFlush(start);

        RequestTypeVersion version = new RequestTypeVersion();
        version.setRequestType(type);
        version.setVersion(1);
        version.setFormSchema(schema);
        version.setDefinition(definition);
        version.setFieldMapping(fieldMapping);
        version.setPublishedAt(Instant.now());
        return versions.saveAndFlush(version);
    }

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            map.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return map;
    }
}
