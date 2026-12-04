package sn.gouv.mfp.workflow.service.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import sn.gouv.mfp.workflow.domain.definition.StepType;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.document.DocumentTemplate;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.request.FormSchema;
import sn.gouv.mfp.workflow.domain.request.RequestType;
import sn.gouv.mfp.workflow.domain.request.RequestTypeStatus;
import sn.gouv.mfp.workflow.domain.request.RequestTypeVersion;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.repository.DocumentTemplateRepository;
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
    private DocumentTemplateRepository templates;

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

        assertThat(documentService.list(submitted.id(), author))
                .extracting(DocumentView::number)
                .containsExactly(document.getDocumentNumber());
        assertThat(documentService.download(submitted.id(), document.getId(), author).filename())
                .isEqualTo(document.getFilename());

        Viewer stranger = new Viewer("test:autre", Set.of(), false);
        assertThatThrownBy(() -> documentService.list(instanceId, stranger))
                .isInstanceOf(WorkflowNotFoundException.class);
        assertThatThrownBy(() -> documentService.download(instanceId, document.getId(), stranger))
                .isInstanceOf(WorkflowNotFoundException.class);
    }

    @Test
    void documents_shouldResolveRequestSubmissionId() {
        SubmissionView submitted = givenSubmission();
        Viewer author = new Viewer(AUTHOR, Set.of(), false);
        List<DocumentView> resolvedDocuments = documentService.list(submitted.id(), author);

        assertThat(resolvedDocuments).isNotEmpty();
        DocumentView document = resolvedDocuments.get(0);
        assertThat(documentService.download(submitted.id(), document.id(), author).filename())
                .isEqualTo(document.filename());
    }

    @Test
    void completion_withADocxTemplate_shouldRenderTheConfiguredDocument() throws Exception {
        DocumentTemplate template = givenDocxTemplate();
        RequestTypeVersion version = givenPublishedVersion(
                template,
                "ACTE/{YYYY}/{DIRECTION}/{SEQ:4}",
                Map.of("nom", "form:nom", "number", "system:number"));
        SubmissionView submitted = submissionsService.submit(
                version.getRequestType().getKey(),
                map("nom", "Awa Diop", "motif", "Congé annuel"),
                AUTHOR);

        executionService.executeTransition(submitted.instanceId(), "VALIDER", AUTHOR, null, null);

        GeneratedDocument document =
                documents.findByInstanceId(submitted.instanceId()).orElseThrow();
        assertThat(document.getDocumentNumber()).matches("ACTE/\\d{4}/DGFP/\\d{4,}");
        assertThat(document.getFilename()).isEqualTo(
                document.getDocumentNumber().replace('/', '-') + ".pdf");

        byte[] pdf = read(storage.load(document.getStorageKey()));
        try (PDDocument parsed = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(parsed);
            assertThat(text).contains("Awa Diop", document.getDocumentNumber());
        }
    }

    private SubmissionView givenSubmission() {
        RequestTypeVersion version = givenPublishedVersion();
        return submissionsService.submit(
                version.getRequestType().getKey(),
                map("nom", "Awa Diop", "motif", "Congé annuel"),
                AUTHOR);
    }

    private RequestTypeVersion givenPublishedVersion() {
        return givenPublishedVersion(null, null, null);
    }

    private RequestTypeVersion givenPublishedVersion(
            DocumentTemplate template, String pattern, Map<String, Object> mapping) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        RequestType type = new RequestType();
        type.setKey("DOCUMENT_" + suffix);
        type.setLabel("Demande de document " + suffix);
        type.setCategory("ETAT_CIVIL");
        type.setStatus(RequestTypeStatus.PUBLISHED);
        if (template != null) {
            type.setDirection("DGFP");
            type.setBureau("BUREAU_SOLDE");
        }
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
        version.setDocumentTemplate(template);
        version.setDocumentNumberPattern(pattern);
        version.setDocumentMapping(mapping);
        version.setPublishedAt(Instant.now());
        return versions.saveAndFlush(version);
    }

    private DocumentTemplate givenDocxTemplate() throws Exception {
        byte[] content = docx("Nom : ${nom}", "Numéro : ${number}");
        DocumentTemplate template = new DocumentTemplate();
        template.setFilename("modele.docx");
        template.setMimeType(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        template.setSizeBytes(content.length);
        template.setSha256Hash("0".repeat(64));
        template.setContent(content);
        template.setPlaceholders(List.of("nom", "number"));
        return templates.saveAndFlush(template);
    }

    private static byte[] docx(String... paragraphs) throws Exception {
        String body = String.join("", List.of(paragraphs).stream()
                .map(text -> "<w:p><w:r><w:t xml:space=\"preserve\">"
                        + text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                        + "</w:t></w:r></w:p>")
                .toList());
        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>%s</w:body>
                </w:document>
                """.formatted(body);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("""
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>
                    """.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(document.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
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
