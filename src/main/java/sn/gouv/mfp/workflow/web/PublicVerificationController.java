package sn.gouv.mfp.workflow.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.exception.WorkflowNotFoundException;
import sn.gouv.mfp.workflow.repository.GeneratedDocumentRepository;

/**
 * Vérification publique par QR code (Sprint 8).
 * <p>
 * Endpoint public en lecture seule, accessible sans authentification.
 * Retourne uniquement les métadonnées non personnelles du document :
 * numéro, date d'émission, service émetteur, statut.
 * Aucune donnée nominative de l'usager n'est divulguée.
 */
@Tag(name = "Vérification publique", description = "Vérification de l'authenticité d'un document par QR code (endpoint public).")
@RestController
@RequestMapping("/api/public/verify")
public class PublicVerificationController {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss", Locale.FRANCE);

    private final GeneratedDocumentRepository documentRepository;

    public PublicVerificationController(GeneratedDocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    @Operation(summary = "Vérifier un document par son code de vérification")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Document trouvé et valide."),
        @ApiResponse(responseCode = "404", description = "Code de vérification inconnu ou document introuvable.")
    })
    @GetMapping("/{code}")
    public ResponseEntity<VerificationResponse> verify(
            @Parameter(description = "Code de vérification (16 caractères alphanumériques).")
            @PathVariable String code) {
        GeneratedDocument document = documentRepository.findByCodeVerification(code)
                .orElseThrow(() -> new WorkflowNotFoundException(
                        "Code de vérification inconnu : " + code));

        WorkflowInstance instance = document.getInstance();
        String emitterService = instance.getScopeDirection() != null && !instance.getScopeDirection().isBlank()
                ? instance.getScopeDirection()
                : "Service inconnu";

        VerificationResponse response = new VerificationResponse(
                document.getDocumentNumber(),
                DATE_FORMAT.format(document.getCreatedAt().atZone(java.time.ZoneId.of("Africa/Dakar"))),
                emitterService,
                "VALID");

        return ResponseEntity.ok(response);
    }

    /**
     * Réponse de vérification publique (lecture seule, sans données personnelles).
     */
    public record VerificationResponse(
            String documentNumber,
            String issuedAt,
            String emitterService,
            String status) {
    }
}
