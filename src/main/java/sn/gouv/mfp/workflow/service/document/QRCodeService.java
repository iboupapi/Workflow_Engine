package sn.gouv.mfp.workflow.service.document;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/**
 * Service de génération et d'incrustation de QR code pour la vérification publique (Sprint 8).
 * <p>
 * Génère un code de vérification unique et l'incruste sous forme de QR code sur le PDF.
 * Le QR code contient l'URL publique de vérification du document.
 */
@Component
public class QRCodeService {

    private static final Logger log = LoggerFactory.getLogger(QRCodeService.class);
    private static final int QR_SIZE = 120;
    private static final float QR_PADDING = 20f;

    @Value("${app.public-verification-url:https://workflow.example.com/verify}")
    private String publicVerificationUrl;

    /**
     * Génère un code de vérification unique (UUID tronqué à 16 caractères alphanumériques).
     *
     * @return code de vérification unique
     */
    public String generateVerificationCode() {
        String uuid = UUID.randomUUID().toString().replace("-", "");
        return uuid.substring(0, 16).toUpperCase();
    }

    /**
     * Construit l'URL de vérification publique à partir du code.
     *
     * @param code code de vérification
     * @return URL complète de vérification
     */
    public String buildVerificationUrl(String code) {
        return publicVerificationUrl + "/" + code;
    }

    /**
     * Applique le QR code sur le PDF fourni si la vérification est activée.
     *
     * @param pdf              contenu PDF déjà généré (octets)
     * @param verificationCode code de vérification à encoder
     * @param verificationConfig configuration de la vérification (peut être null)
     * @return le PDF avec le QR code appliqué, ou le PDF inchangé si désactivé
     * @throws IllegalStateException si le PDF est invalide ou si l'application du QR code échoue
     */
    public byte[] applyQRCode(byte[] pdf, String verificationCode, Map<String, Object> verificationConfig) {
        if (pdf == null || pdf.length == 0) {
            return pdf;
        }
        if (verificationCode == null || verificationCode.isBlank()) {
            return pdf;
        }
        if (verificationConfig == null || !Boolean.TRUE.equals(verificationConfig.get("enabled"))) {
            return pdf;
        }

        File tempFile = null;
        try {
            tempFile = File.createTempFile("wf-qrcode-", ".pdf");
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                fos.write(pdf);
            }
            try (PDDocument document = PDFParser.load(tempFile)) {
                String position = String.valueOf(verificationConfig.getOrDefault("position", "bottom-right"));
                String verificationUrl = buildVerificationUrl(verificationCode);

                for (PDPage page : document.getPages()) {
                    try (PDPageContentStream content = new PDPageContentStream(
                            document, page, PDPageContentStream.AppendMode.APPEND, true)) {
                        drawQRCode(content, page, document, verificationUrl, position);
                    }
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                document.save(out);
                return out.toByteArray();
            }
        } catch (IOException e) {
            throw new IllegalStateException("Application du QR code sur le PDF impossible.", e);
        } finally {
            if (tempFile != null) {
                tempFile.delete();
            }
        }
    }

    private void drawQRCode(PDPageContentStream content, PDPage page, PDDocument document,
            String verificationUrl, String position) throws IOException {
        byte[] qrImageBytes = generateQRCodeImage(verificationUrl);
        PDImageXObject qrImage = PDImageXObject.createFromByteArray(document, qrImageBytes, "qrcode");

        float width = QR_SIZE;
        float height = width;
        PDRectangle mediaBox = page.getMediaBox();
        float x, y;
        switch (position == null ? "bottom-right" : position) {
            case "bottom-left" -> {
                x = QR_PADDING;
                y = QR_PADDING;
            }
            case "top-left" -> {
                x = QR_PADDING;
                y = mediaBox.getHeight() - height - QR_PADDING;
            }
            case "top-right" -> {
                x = mediaBox.getWidth() - width - QR_PADDING;
                y = mediaBox.getHeight() - height - QR_PADDING;
            }
            default -> { // bottom-right
                x = mediaBox.getWidth() - width - QR_PADDING;
                y = QR_PADDING;
            }
        }
        content.drawImage(qrImage, x, y, width, height);
    }

    private byte[] generateQRCodeImage(String text) throws IOException {
        try {
            QRCodeWriter qrCodeWriter = new QRCodeWriter();
            BitMatrix bitMatrix = qrCodeWriter.encode(text, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE);
            ByteArrayOutputStream pngOutputStream = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(bitMatrix, "PNG", pngOutputStream);
            return pngOutputStream.toByteArray();
        } catch (Exception e) {
            throw new IOException("Génération du QR code impossible pour : " + text, e);
        }
    }
}
