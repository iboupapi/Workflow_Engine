package sn.gouv.mfp.workflow.domain.request;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Pièce requise par version de formulaire (Sprint 7) : libellé, caractère obligatoire
 * ou optionnel, types MIME autorisés et taille maximale.
 */
@Entity
@Table(
        name = "required_document",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_request_version_doc_code",
                columnNames = {"request_type_version_id", "code"}))
@Getter
@Setter
@NoArgsConstructor
public class RequiredDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_type_version_id", nullable = false)
    private RequestTypeVersion requestTypeVersion;

    @Column(nullable = false, length = 64)
    private String code;

    @Column(nullable = false, length = 255)
    private String label;

    @Column(nullable = false)
    private boolean required = true;

    @Column(name = "mime_types", length = 255)
    private String mimeTypes;

    @Column(name = "max_size_bytes")
    private Long maxSizeBytes;
}
