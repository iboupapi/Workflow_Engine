package sn.gouv.mfp.workflow.service.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import sn.gouv.mfp.workflow.domain.definition.StepType;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.request.FormSchema;
import sn.gouv.mfp.workflow.domain.request.RequestType;
import sn.gouv.mfp.workflow.domain.request.RequestTypeStatus;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.repository.FormSchemaRepository;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeRepository;
import sn.gouv.mfp.workflow.repository.RequestTypeVersionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowDefinitionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;
import sn.gouv.mfp.workflow.repository.WorkflowTransitionRepository;
import sn.gouv.mfp.workflow.service.RequestSubmissionService;
import sn.gouv.mfp.workflow.service.RequestSubmissionService.SubmissionView;
import sn.gouv.mfp.workflow.service.WorkflowExecutionService;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;
import sn.gouv.mfp.workflow.service.attachment.AttachmentStorage;
import sn.gouv.mfp.workflow.service.document.FinalDocumentService.DocumentDownload;
import sn.gouv.mfp.workflow.service.document.FinalDocumentService.DocumentView;

/**
 * FRM-06 : la clôture d'un dossier produit un PDF numéroté, scellé et rattaché au dossier.
 * <p>
 * Le test n'est volontairement <strong>pas transactionnel</strong> : le document est produit
 * par un écouteur {@code BEFORE_COMMIT}, donc seule une vraie clôture (commit) le déclenche.
 */
@SpringBootTest
class FinalDocumentServiceTest {

    private static final String AUTHOR = "test:usager-doc";

    private static final Map<String, Object> FORM_SCHEMA = Map.of(
            "$schema", "https://json-schema.org/draft/2020-12/schema",
            "type", "object",
            "properties", Map.of(
                    "nom", Map.of("type", "string"),
                    "motif", Map.of("type", "string")),
            "required", List.of("nom"),
            "additionalProperties", false);

    @Autowired
    private RequestSubmissionService submissionsService;

    @Autowired
    private WorkflowExecutionService executionService;

    @Autowired
    private FinalDocumentService documentService;

    @Autowired
    private GeneratedDocumentRepository documents;

    @Autowired
    private AttachmentStorage storage;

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
    private WorkflowTransitionRepository transitions;

    @Test
    void completion_shouldGenerateANumberedPdfAttachedToTheFolder() throws Exception {
        SubmissionView submitted = givenSubmission();
        UUID instanceId = submitted.instanceId();

        // Clôture : transition vers une étape END ; le document doit être produit au commit.
        executionService.executeTransition(instanceId, "VALIDER", AUTHOR, null, null);

        GeneratedDocument document = documents.findByInstanceId(instanceId).orElseThrow();
        assertThat(document.getDocumentNumber()).matches("ACT-\\d{4}-[A-Z0-9-]{2,16}-\\d{4,}");
        assertThat(document.getFilename()).isEqualTo(document.getDocumentNumber() + ".pdf");
        assertThat(document.getMimeType()).isEqualTo("application/pdf");
        assertThat(document.getSizeBytes()).isPositive();
        assertThat(document.getSha256Hash()).matches("[0-9a-f]{64}");

        byte[] pdf = read(storage.load(document.getStorageKey()));
        assertThat(pdf.length).isEqualTo(document.getSizeBytes());
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument parsed = Loader.loadPDF(pdf)) {
            assertThat(parsed.getNumberOfPages()).isGreaterThanOrEqualTo(1);
        }

        // Idempotence : une nouvelle génération rend le document déjà émis.
        assertThat(documentService.generate(instanceId).getId()).isEqualTo(document.getId());

        // Lecture sous les règles du dossier : l'auteur voit et télécharge, un tiers non.
        Viewer author = new Viewer(AUTHOR, Set.of(), false);
        List<DocumentView> list = documentService.list(instanceId, author);
        assertThat(list).extracting(DocumentView::number).containsExactly(document.getDocumentNumber());
        DocumentDownload download = documentService.download(instanceId, document.getId(), author);
        assertThat(download.filename()).isEqualTo(document.getFilename());
        assertThat(download.sha256Hash()).isEqualTo(document.getSha256Hash());

        Viewer stranger = new Viewer("test:autre", Set.of(), false);
        assertThatThrownBy(() -> documentService.list(instanceId, stranger))
                .isInstanceOf(WorkflowNotFoundException.class);
        assertThatThrownBy(() -> documentService.download(instanceId, document.getId(), stranger))
                .isInstanceOf(WorkflowNotFoundException.class);
    }

    private SubmissionView givenSubmission() {
        RequestTypeVersion version = givenPublishedVersion();
        return submissionsService.submit(
                version.getRequestType().getKey(),
                map("nom", "Awa Diop", "motif", "Congé annuel"),
                AUTHOR);
    }

    private RequestTypeVersion givenPublishedVersion() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        RequestType type = new RequestType();
        type.setKey("DOCUMENT_" + suffix);
        type.setLabel("Demande de document " + suffix);
        type.setCategory("ETAT_CIVIL");
        type.setStatus(RequestTypeStatus.PUBLISHED);
        type = requestTypes.saveAndFlush(type);

        FormSchema schema = new FormSchema();
        schema.setJsonSchema(FORM_SCHEMA);
        formSchemas.saveAndFlush(schema);

        WorkflowDefinition definition = new WorkflowDefinition();
        definition.setKey("DOCUMENT_CIRCUIT_" + suffix);
        definition.setVersion(1);
        definition.setName("Circuit " + suffix);
        definition = definitions.saveAndFlush(definition);

        WorkflowStep start = new WorkflowStep();
        start.setDefinition(definition);
        start.setStepKey("DEPOT");
        start.setType(StepType.START);
        start = steps.saveAndFlush(start);

        WorkflowStep end = new WorkflowStep();
        end.setDefinition(definition);
        end.setStepKey("FIN");
        end.setType(StepType.END);
        steps.saveAndFlush(end);

        WorkflowTransition transition = new WorkflowTransition();
        transition.setSourceStep(start);
        transition.setAction("VALIDER");
        transition.setTargetStepKey("FIN");
        transitions.saveAndFlush(transition);

        RequestTypeVersion version = new RequestTypeVersion();
        version.setRequestType(type);
        version.setVersion(1);
        version.setFormSchema(schema);
        version.setDefinition(definition);
        version.setFieldMapping(Map.of());
        version.setPublishedAt(Instant.now());
        return versions.saveAndFlush(version);
    }

    private static byte[] read(InputStream content) throws Exception {
        try (InputStream in = content) {
            return in.readAllBytes();
        }
    }

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            values.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return values;
    }
}
