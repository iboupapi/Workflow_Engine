package sn.gouv.mfp.workflow.domain.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

/**
 * Document final d'un dossier (FRM-06) : PDF généré par le moteur à la clôture, numéroté
 * et scellé. Le contenu vit hors base sous une clé opaque ; cette ligne porte le numéro
 * officiel, l'empreinte SHA-256 et les métadonnées de mise à disposition.
 * <p>
 * Immutable après émission (V17) : ni le numéro, ni le contenu, ni les métadonnées ne se
 * réécrivent. Le document n'est pas signé à ce stade (décision produit : signature dans
 * un lot ultérieur) ; le PDF le mentionne explicitement.
 */
@Entity
@Table(name = "generated_document")
@Getter
@Setter
@NoArgsConstructor
public class GeneratedDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Dossier clôturé auquel le document se rattache (un seul document par dossier). */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instance_id", nullable = false)
    private WorkflowInstance instance;

    /** Numéro officiel, unique et définitif (ex. ACT-2026-DGFP-0042). */
    @Column(name = "document_number", nullable = false, length = 64)
    private String documentNumber;

    /** Code unique de vérification publique pour authentifier un document via QR code (Sprint 8). */
    @Column(name = "code_verification", length = 64, unique = true)
    private String codeVerification;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(name = "mime_type", nullable = false, length = 128)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "sha256_hash", nullable = false, length = 64)
    private String sha256Hash;

    @Column(name = "storage_key", nullable = false, length = 1024)
    private String storageKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
