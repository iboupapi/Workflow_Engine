package sn.gouv.mfp.workflow.service.document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

/**
 * Rend un modèle DOCX en PDF : les paragraphes du modèle sont repris dans l'ordre,
 * les placeholders {@code ${...}} étant remplacés par les valeurs du dossier.
 * <p>
 * La conversion reste volontairement textuelle (police standard, mise en page A4) :
 * elle ne dépend d'aucun binaire externe et garantit un PDF lisible et archivable.
 * Les enrichissements Word (images, tableaux, styles) ne sont pas reproduits.
 */
@Component
public class DocxTemplateRenderer {

    private static final float MARGIN = 56f;
    private static final float BODY_SIZE = 11f;
    private static final float LEADING = 16f;
    private static final float PARAGRAPH_GAP = 6f;

    public byte[] render(byte[] template, Map<String, String> values) {
        List<String> paragraphs;
        try {
            paragraphs = new DocxTemplateParser().paragraphs(template);
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Le modèle DOCX du document final est illisible : " + e.getMessage(), e);
        }
        try (PDDocument pdf = new PDDocument()) {
            Writer writer = new Writer(pdf);
            for (String paragraph : paragraphs) {
                String text = replace(paragraph, values).strip();
                if (text.isEmpty()) {
                    writer.gap(PARAGRAPH_GAP);
                } else {
                    for (String line : text.split("\\R", -1)) {
                        writer.paragraph(line);
                    }
                    writer.gap(PARAGRAPH_GAP);
                }
            }
            writer.footer();
            writer.close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Génération du PDF depuis le modèle impossible.", e);
        }
    }

    static String replace(String text, Map<String, String> values) {
        Matcher matcher = DocxTemplateParser.placeholderPattern().matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = values.getOrDefault(matcher.group(1), "");
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static final class Writer {

        private final PDDocument pdf;
        private final PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private PDPageContentStream content;
        private float y;

        Writer(PDDocument pdf) throws IOException {
            this.pdf = pdf;
            newPage();
        }

        private void newPage() throws IOException {
            if (content != null) {
                content.close();
            }
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);
            content = new PDPageContentStream(pdf, page);
            y = PDRectangle.A4.getHeight() - MARGIN;
        }

        void paragraph(String text) throws IOException {
            for (String line : wrap(text)) {
                ensure(LEADING);
                y -= LEADING;
                content.beginText();
                content.setFont(font, BODY_SIZE);
                content.newLineAtOffset(MARGIN, y);
                content.showText(sanitize(line));
                content.endText();
            }
        }

        void gap(float points) {
            y -= points;
        }

        void footer() throws IOException {
            String page = "Page " + pdf.getNumberOfPages();
            float width = font.getStringWidth(page) / 1000f * 8f;
            content.beginText();
            content.setFont(font, 8);
            content.newLineAtOffset(PDRectangle.A4.getWidth() - MARGIN - width, MARGIN / 2f);
            content.showText(page);
            content.endText();
        }

        void close() throws IOException {
            content.close();
        }

        private void ensure(float height) throws IOException {
            if (y - height < MARGIN) {
                newPage();
            }
        }

        private List<String> wrap(String text) throws IOException {
            List<String> lines = new ArrayList<>();
            if (text == null || text.isBlank()) {
                return lines;
            }
            float max = PDRectangle.A4.getWidth() - 2 * MARGIN;
            StringBuilder current = new StringBuilder();
            for (String word : text.split("\\s+")) {
                String candidate = current.isEmpty() ? word : current + " " + word;
                float width = font.getStringWidth(sanitize(candidate)) / 1000f * BODY_SIZE;
                if (width > max && !current.isEmpty()) {
                    lines.add(current.toString());
                    current = new StringBuilder(word);
                } else {
                    current = new StringBuilder(candidate);
                }
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
            }
            return lines;
        }

        private static String sanitize(String text) {
            StringBuilder out = new StringBuilder(text.length());
            for (char c : text.toCharArray()) {
                out.append(c < 256 ? c : '?');
            }
            return out.toString();
        }
    }
}
