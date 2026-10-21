package sn.gouv.mfp.workflow.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import sn.gouv.mfp.workflow.service.WorkflowReadService.Viewer;
import sn.gouv.mfp.workflow.service.document.FinalDocumentService;
import sn.gouv.mfp.workflow.service.document.FinalDocumentService.DocumentView;

/**
 * Document final d'un dossier (FRM-06) : liste des documents émis et téléchargement du
 * PDF numéroté. Les règles de visibilité sont celles du dossier (404 s'il est invisible).
 */
@Tag(name = "Document final", description = "PDF numéroté produit à la clôture du dossier.")
@RestController
@RequestMapping("/api/instances/{instanceId}/documents")
public class FinalDocumentController {

    private final FinalDocumentService documentService;

    public FinalDocumentController(FinalDocumentService documentService) {
        this.documentService = documentService;
    }

    @Operation(summary = "Lister les documents finaux d'un dossier")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Documents émis (liste vide avant clôture)."),
        @ApiResponse(responseCode = "401", description = "Non authentifié."),
        @ApiResponse(responseCode = "404", description = "Dossier inconnu ou non visible.")
    })
    @GetMapping
    public List<DocumentView> list(
            @Parameter(description = "Identifiant du dossier.") @PathVariable UUID instanceId,
            Authentication authentication) {
        return documentService.list(instanceId, Viewer.from(authentication));
    }

    @Operation(summary = "Télécharger le document final")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Contenu du PDF."),
        @ApiResponse(responseCode = "401", description = "Non authentifié."),
        @ApiResponse(responseCode = "404", description = "Document ou dossier inconnu, ou dossier non visible.")
    })
    @GetMapping("/{documentId}")
    public ResponseEntity<Resource> download(
            @Parameter(description = "Identifiant du dossier.") @PathVariable UUID instanceId,
            @Parameter(description = "Identifiant du document.") @PathVariable UUID documentId,
            Authentication authentication) {
        FinalDocumentService.DocumentDownload download =
                documentService.download(instanceId, documentId, Viewer.from(authentication));
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(download.filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Content-SHA256", download.sha256Hash())
                .contentType(MediaType.parseMediaType(download.mimeType()))
                .contentLength(download.sizeBytes())
                .body(new InputStreamResource(download.content()));
    }
}
