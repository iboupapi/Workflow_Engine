package sn.gouv.mfp.workflow.service.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;

/** Lecture des modèles DOCX et rendu PDF textuel, sans dépendance Office. */
class DocxTemplateServiceTest {

    private final DocxTemplateParser parser = new DocxTemplateParser();
    private final DocxTemplateRenderer renderer = new DocxTemplateRenderer();

    @Test
    void parser_shouldExtractDistinctPlaceholdersInOrder() throws Exception {
        byte[] docx = docx(
                "République du Sénégal",
                "Nom : ${nom}",
                "Numéro : ${number}",
                "Nom répété : ${nom}");

        assertThat(parser.placeholders(docx)).containsExactly("nom", "number");
        assertThat(parser.paragraphs(docx)).containsExactly(
                "République du Sénégal",
                "Nom : ${nom}",
                "Numéro : ${number}",
                "Nom répété : ${nom}");
    }

    @Test
    void renderer_shouldReplacePlaceholdersAndProduceAReadablePdf() throws Exception {
        byte[] docx = docx(
                "ACTE OFFICIEL",
                "Bénéficiaire : ${nom}",
                "Numéro : ${number}",
                "Direction : ${direction}");

        byte[] pdf = renderer.render(docx, Map.of(
                "nom", "Awa Diop",
                "number", "ACTE/2026/DGFP/0001",
                "direction", "DGFP"));

        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("ACTE OFFICIEL", "Awa Diop", "ACTE/2026/DGFP/0001", "DGFP");
        }
    }

    @Test
    void parser_shouldRejectANonDocxFile() {
        assertThatThrownBy(() -> parser.placeholders("pas un docx".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("DOCX");
    }

    @Test
    void parser_shouldRejectAZipWithoutDocumentXml() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("word/styles.xml"));
            zip.write("<styles/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        assertThatThrownBy(() -> parser.placeholders(out.toByteArray()))
                .isInstanceOf(WorkflowValidationException.class)
                .hasMessageContaining("word/document.xml");
    }

    private static byte[] docx(String... paragraphs) throws IOException {
        String body = String.join("", List.of(paragraphs).stream()
                .map(text -> "<w:p><w:r><w:t xml:space=\"preserve\">"
                        + escape(text) + "</w:t></w:r></w:p>")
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
                      <Default Extension="xml" ContentType="application/xml"/>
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

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
