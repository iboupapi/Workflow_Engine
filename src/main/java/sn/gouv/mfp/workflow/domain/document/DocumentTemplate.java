package sn.gouv.mfp.workflow.domain.document;

import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Type;
import org.hibernate.type.SqlTypes;

/**
 * Modèle DOCX déposé par l'administration pour le document final d'un type de demande.
 * Le contenu est conservé en base et reste immuable : une correction passe par un nouveau
 * modèle, les versions déjà publiées gardant celui qu'elles ont choisi.
 */
@Entity
@Table(name = "document_template")
@Getter
@Setter
@NoArgsConstructor
public class DocumentTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(name = "mime_type", nullable = false, length = 128)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "sha256_hash", nullable = false, length = 64)
    private String sha256Hash;

    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] content;

    /** Placeholders détectés à l'upload ({@code ${nom}} donne {@code nom}). */
    @Type(JsonType.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> placeholders = new ArrayList<>();

    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt = Instant.now();
}
