package sn.gouv.mfp.workflow.service.document;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Applique un cachet (image ou bloc de texte encadrÃ©) sur chaque page d'un PDF
 * dÃ©jÃ gÃ©nÃ©, selon la configuration {@code stamp} du bloc {@code document:} du circuit.
 * <p>
 * Si le cachet est dÃ©sactivÃ© ({@code enabled = false}) ou absent, le PDF est retournÃ©
 * tel quel sans modification.
 */
@Component
public class PdfStampService {

    private static final Logger log = LoggerFactory.getLogger(PdfStampService.class);
    private static final PDFont STAMP_FONT = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private static final float STAMP_SIZE = 10f;
    private static final float STAMP_PADDING = 20f;
    private static final String DEFAULT_TEXT = "CACHE OFFICIEL";

    /**
     * Applique le cachet configurÃ© sur le PDF fourni.
     *
     * @param pdf        contenu PDF dÃ©jÃ gÃ©nÃ© (octets)
     * @param stampConfig configuration du cachet (peut Ãatre null)
     * @return le PDF avec le cachet appliquÃ©, ou le PDF inchangÃ© si dÃ©sactivÃ©
     * @throws IllegalStateException si le PDF est invalide ou si l'application du cachet Ã©choue
     */
    public byte[] applyStamp(byte[] pdf, Map<String, Object> stampConfig) {
        if (pdf == null || pdf.length == 0) {
            return pdf;
        }
        if (stampConfig == null || !Boolean.TRUE.equals(stampConfig.get("enabled"))) {
            return pdf;
        }
        File tempFile = null;
        try {
            tempFile = File.createTempFile("wf-stamp-", ".pdf");
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                fos.write(pdf);
            }
            try (PDDocument document = PDFParser.load(tempFile)) {
                String position = String.valueOf(stampConfig.getOrDefault("position", "bottom-right"));
                String imageKey = (String) stampConfig.get("imageKey");

                for (PDPage page : document.getPages()) {
                    try (PDPageContentStream content = new PDPageContentStream(
                            document, page, PDPageContentStream.AppendMode.APPEND, true)) {
                        if (imageKey != null && !imageKey.isBlank()) {
                            drawImageStamp(content, page, document, imageKey, position);
                        } else {
                            drawTextStamp(content, page, position);
                        }
                    }
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                document.save(out);
                return out.toByteArray();
            }
        } catch (IOException e) {
            throw new IllegalStateException("Application du cachet sur le PDF impossible.", e);
        } finally {
            if (tempFile != null) {
                tempFile.delete();
            }
        }
    }

    private void drawImageStamp(PDPageContentStream content, PDPage page, PDDocument document,
            String imageKey, String position) throws IOException {
        PDImageXObject image = loadImage(document, imageKey);
        if (image == null) {
            drawTextStamp(content, page, position);
            return;
        }
        float width = 80f;
        float height = width * image.getHeight() / (float) image.getWidth();
        PDRectangle mediaBox = page.getMediaBox();
        float x, y;
        switch (position == null ? "bottom-right" : position) {
            case "bottom-left" -> {
                x = STAMP_PADDING;
                y = STAMP_PADDING;
            }
            case "top-left" -> {
                x = STAMP_PADDING;
                y = mediaBox.getHeight() - height - STAMP_PADDING;
            }
            case "top-right" -> {
                x = mediaBox.getWidth() - width - STAMP_PADDING;
                y = mediaBox.getHeight() - height - STAMP_PADDING;
            }
            default -> { // bottom-right
                x = mediaBox.getWidth() - width - STAMP_PADDING;
                y = STAMP_PADDING;
            }
        }
        content.drawImage(image, x, y, width, height);
    }

    private void drawTextStamp(PDPageContentStream content, PDPage page, String position)
            throws IOException {
        PDRectangle mediaBox = page.getMediaBox();
        float fontSize = STAMP_SIZE;
        float textWidth = STAMP_FONT.getStringWidth(DEFAULT_TEXT) / 1000f * fontSize;
        float boxWidth = textWidth + 2 * STAMP_PADDING;
        float boxHeight = fontSize + 2 * STAMP_PADDING;
        float x, y;
        switch (position == null ? "bottom-right" : position) {
            case "bottom-left" -> {
                x = STAMP_PADDING;
                y = STAMP_PADDING;
            }
            case "top-left" -> {
                x = STAMP_PADDING;
                y = mediaBox.getHeight() - boxHeight - STAMP_PADDING;
            }
            case "top-right" -> {
                x = mediaBox.getWidth() - boxWidth - STAMP_PADDING;
                y = mediaBox.getHeight() - boxHeight - STAMP_PADDING;
            }
            default -> { // bottom-right
                x = mediaBox.getWidth() - boxWidth - STAMP_PADDING;
                y = STAMP_PADDING;
            }
        }
        // Bordure du cachet
        content.moveTo(x, y);
        content.lineTo(x + boxWidth, y);
        content.lineTo(x + boxWidth, y + boxHeight);
        content.lineTo(x, y + boxHeight);
        content.closeAndStroke();
        // Texte centrÃ©
        content.beginText();
        content.setFont(STAMP_FONT, fontSize);
        content.newLineAtOffset(x + STAMP_PADDING, y + STAMP_PADDING / 2f);
        content.showText(DEFAULT_TEXT);
        content.endText();
    }

    private PDImageXObject loadImage(PDDocument document, String imageKey) throws IOException {
        // Tentative de chargement depuis les ressources du classpath (racine)
        String resourcePath = "stamps/" + imageKey;
        ClassLoader cl = PdfStampService.class.getClassLoader();
        InputStream is = cl.getResourceAsStream(resourcePath);
        if (is == null) {
            // Fallback : tentative directe avec la clÃ© comme chemin
            is = cl.getResourceAsStream(imageKey);
        }
        if (is == null) {
            log.warn("Image de cachet introuvable : {} (ressource {}), fallback texte", imageKey, resourcePath);
            return null;
        }
        try (InputStream input = is) {
            byte[] bytes = input.readAllBytes();
            return PDImageXObject.createFromByteArray(document, bytes, imageKey);
        }
    }
}
