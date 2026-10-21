package sn.gouv.mfp.workflow.domain.request;

import io.hypersistence.utils.hibernate.type.json.JsonType;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Type;
import org.hibernate.type.SqlTypes;

/**
 * FRM-04 — version d'une saisie de demande.
 * <p>
 * La demande soumise ({@link RequestSubmission}) est immuable : la saisie d'origine reste
 * la version 1, et chaque ré-soumission ajoute une version numérotée. Les lignes ne se
 * modifient ni ne se suppriment (V16) ; l'ordre des versions est l'ordre des corrections.
 */
@Entity
@Table(name = "request_submission_revision")
@Getter
@Setter
@NoArgsConstructor
public class RequestSubmissionRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_id", nullable = false)
    private RequestSubmission submission;

    /** Numéro de version, à partir de 1 (1 = soumission initiale). */
    @Column(nullable = false)
    private int version;

    /** Copie intégrale de la saisie à cette version. */
    @Type(JsonType.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "form_data", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> formData = new LinkedHashMap<>();

    /** Identité certifiée du demandeur auteur de la révision (nomEmetteur:sub). */
    @Column(name = "submitted_by", length = 512, nullable = false)
    private String submittedBy;

    /** Motif de la révision (facultatif), par exemple la correction demandée. */
    @Column(length = 1024)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
