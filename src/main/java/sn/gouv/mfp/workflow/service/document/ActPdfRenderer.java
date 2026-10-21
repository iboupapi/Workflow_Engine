package sn.gouv.mfp.workflow.service.document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

/**
 * Rendu PDF du document final (FRM-06) : mise en page A4, en-tête ministériel, titre,
 * numéro officiel, corps « libellé : valeur » et trace du circuit.
 * <p>
 * Génération <strong>directe</strong> (pas de modèle DOCX converti) : les polices sont
 * celles du standard PDF (Helvetica), le contenu est le texte du dossier. Aucune signature
 * n'est apposée à ce stade (décision produit) — la mention correspondante est imprimée.
 */
@Component
public class ActPdfRenderer {

    private static final float MARGIN = 56f;
    private static final float BODY_SIZE = 10.5f;
    private static final float LEADING = 15f;

    public byte[] render(ActDocument document) {
        try (PDDocument pdf = new PDDocument()) {
            Writer writer = new Writer(pdf);
            writer.centered(document.country(), 11, true);
            writer.centered(document.ministry(), 12, true);
            writer.gap(6);
            writer.centered(document.title(), 16, true);
            writer.gap(4);
            writer.centered("N° " + document.number(), 12, true);
            writer.rule();
            writer.line("Dossier", document.dossierId());
            writer.line("Demandeur", document.initiator());
            writer.line("Circuit", document.circuit());
            writer.line("Date de décision", document.decisionDate());
            writer.gap(8);
            writer.heading("Objet de la demande");
            for (ActDocument.Field field : document.fields()) {
                writer.line(field.label(), field.value());
            }
            if (!document.trail().isEmpty()) {
                writer.gap(8);
                writer.heading("Circuit parcouru");
                for (String step : document.trail()) {
                    writer.bullet(step);
                }
            }
            writer.gap(10);
            writer.paragraph(document.mention());
            writer.footer(document.number());
            writer.close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Génération du PDF impossible.", e);
        }
    }

    /** Écrivain séquentiel paginé : gère les sauts de page et le pied de page. */
    private static final class Writer {

        private final PDDocument pdf;
        private final PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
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

        void centered(String text, float size, boolean strong) throws IOException {
            PDFont font = strong ? bold : regular;
            for (String line : wrap(text, font, size)) {
                float width = font.getStringWidth(line) / 1000f * size;
                ensure(LEADING);
                write(line, font, size, (PDRectangle.A4.getWidth() - width) / 2f);
            }
        }

        void heading(String text) throws IOException {
            centered(text, 11, true);
            gap(2);
        }

        void line(String label, String value) throws IOException {
            if (value == null || value.isBlank()) {
                return;
            }
            List<String> wrapped = wrap(label + " : " + value, regular, BODY_SIZE);
            for (String part : wrapped) {
                ensure(LEADING);
                write(part, regular, BODY_SIZE, MARGIN);
            }
        }

        void bullet(String text) throws IOException {
            List<String> wrapped = wrap("- " + text, regular, BODY_SIZE);
            for (String part : wrapped) {
                ensure(LEADING);
                write(part, regular, BODY_SIZE, MARGIN);
            }
        }

        void paragraph(String text) throws IOException {
            for (String part : wrap(text, regular, BODY_SIZE)) {
                ensure(LEADING);
                write(part, regular, BODY_SIZE, MARGIN);
            }
        }

        void rule() throws IOException {
            gap(4);
            content.moveTo(MARGIN, y);
            content.lineTo(PDRectangle.A4.getWidth() - MARGIN, y);
            content.setLineWidth(0.8f);
            content.stroke();
            gap(8);
        }

        void gap(float points) {
            y -= points;
        }

        void footer(String number) throws IOException {
            content.beginText();
            content.setFont(regular, 8);
            content.newLineAtOffset(MARGIN, MARGIN / 2f);
            content.showText(number);
            content.endText();
            String page = "Page " + pdf.getNumberOfPages();
            float width = regular.getStringWidth(page) / 1000f * 8f;
            content.beginText();
            content.setFont(regular, 8);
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

        private void write(String text, PDFont font, float size, float x) throws IOException {
            y -= LEADING;
            content.beginText();
            content.setFont(font, size);
            content.newLineAtOffset(x, y);
            content.showText(sanitize(text));
            content.endText();
        }

        /** Découpe un texte en lignes tenant dans la largeur utile. */
        private static List<String> wrap(String text, PDFont font, float size) throws IOException {
            List<String> lines = new ArrayList<>();
            if (text == null || text.isBlank()) {
                return lines;
            }
            float max = PDRectangle.A4.getWidth() - 2 * MARGIN;
            StringBuilder current = new StringBuilder();
            for (String word : text.replace('\n', ' ').split("\\s+")) {
                String candidate = current.isEmpty() ? word : current + " " + word;
                float width = font.getStringWidth(sanitize(candidate)) / 1000f * size;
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

        /** Les polices standard PDF n'encodent pas tout Unicode : on remplace l'inconnu. */
        private static String sanitize(String text) {
            StringBuilder out = new StringBuilder(text.length());
            for (char c : text.toCharArray()) {
                out.append(c < 256 ? c : '?');
            }
            return out.toString();
        }
    }
}
