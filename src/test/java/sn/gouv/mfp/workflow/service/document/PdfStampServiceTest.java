package sn.gouv.mfp.workflow.service.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

class PdfStampServiceTest {

    private final PdfStampService service = new PdfStampService();

    private byte[] simplePdf() throws IOException {
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void applyStamp_withNullConfig_shouldReturnOriginalPdf() throws IOException {
        byte[] pdf = simplePdf();
        byte[] result = service.applyStamp(pdf, null);
        assertThat(result).isEqualTo(pdf);
    }

    @Test
    void applyStamp_withDisabledStamp_shouldReturnOriginalPdf() throws IOException {
        byte[] pdf = simplePdf();
        Map<String, Object> config = new HashMap<>();
        config.put("enabled", false);
        byte[] result = service.applyStamp(pdf, config);
        assertThat(result).isEqualTo(pdf);
    }

    @Test
    void applyStamp_withEmptyPdf_shouldReturnEmpty() {
        byte[] result = service.applyStamp(new byte[0], Map.of("enabled", true));
        assertThat(result).isEmpty();
    }

    @Test
    void applyStamp_withEnabledTextStamp_shouldReturnModifiedPdf() throws IOException {
        byte[] pdf = simplePdf();
        Map<String, Object> config = new HashMap<>();
        config.put("enabled", true);
        config.put("position", "bottom-right");
        byte[] result = service.applyStamp(pdf, config);
        assertThat(result).isNotEqualTo(pdf).isNotEmpty();
    }

    @Test
    void applyStamp_withImageStamp_shouldApplyImage() throws IOException {
        byte[] pdf = simplePdf();
        Map<String, Object> config = new HashMap<>();
        config.put("enabled", true);
        config.put("imageKey", "stamp-test.png");
        config.put("position", "bottom-right");
        byte[] result = service.applyStamp(pdf, config);
        assertThat(result).isNotEqualTo(pdf).isNotEmpty();
    }

    @Test
    void applyStamp_withMissingImage_shouldFallbackToText() throws IOException {
        byte[] pdf = simplePdf();
        Map<String, Object> config = new HashMap<>();
        config.put("enabled", true);
        config.put("imageKey", "nonexistent-stamp.png");
        config.put("position", "top-left");
        byte[] result = service.applyStamp(pdf, config);
        assertThat(result).isNotEqualTo(pdf).isNotEmpty();
    }

    @Test
    void applyStamp_allPositions_shouldProduceValidPdf() throws IOException {
        byte[] pdf = simplePdf();
        for (String position : new String[] {"bottom-right", "bottom-left", "top-left", "top-right"}) {
            Map<String, Object> config = new HashMap<>();
            config.put("enabled", true);
            config.put("position", position);
            byte[] result = service.applyStamp(pdf, config);
            assertThat(result).isNotEqualTo(pdf).isNotEmpty();
        }
    }
}
