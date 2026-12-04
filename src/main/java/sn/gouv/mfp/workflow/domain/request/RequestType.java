package sn.gouv.mfp.workflow.domain.request;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Type de demande proposé à l'usager (ex. "CERTIFICAT_TRAVAIL"). Le référentiel ne porte que
 * l'identité fonctionnelle ; le contenu (formulaire et circuit) vit dans
 * {@link RequestTypeVersion}, figé à la publication.
 */
@Entity
@Table(
        name = "request_type",
        uniqueConstraints = @UniqueConstraint(name = "uk_request_type_key", columnNames = {"type_key"}))
@Getter
@Setter
@NoArgsConstructor
public class RequestType {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Clé métier du type de demande. "key" étant réservé en SQL, la colonne s'appelle type_key. */
    @Column(name = "type_key", nullable = false, length = 255)
    private String key;

    /** Libellé présenté à l'usager. */
    @Column(nullable = false, length = 255)
    private String label;

    /** Catégorie de rattachement (string, rétrocompatibilité admin). */
    @Column(length = 128)
    private String category;

    /** Catégorie de rattachement (relationnelle, Sprint 7). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private RequestCategory categoryEntity;

    /** Direction émettrice par défaut : périmètre initial du dossier à la soumission. */
    @Column(length = 64)
    private String direction;

    /** Bureau émetteur par défaut : affinage facultatif du périmètre initial. */
    @Column(length = 64)
    private String bureau;

    /** Délai de traitement en jours (Sprint 7). */
    @Column(name = "processing_delay_days")
    private Integer processingDelayDays;

    /** Service traitant par défaut (Sprint 7). */
    @Column(name = "assigned_service_id", length = 64)
    private String assignedServiceId;

    /** Application propriétaire (ex. "E_SERVICES", "GIRAFE"). */
    @Column(name = "owner_app", length = 64)
    private String ownerApp;

    /** Code service ou entité associée. */
    @Column(name = "service_code", length = 64)
    private String serviceCode;

    /** Notes d'information sur la démarche (Sprint 7). */
    @Column(columnDefinition = "text")
    private String notes;

    /** Statut courant du référentiel (contraint à DRAFT/PUBLISHED/RETIRED en base). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RequestTypeStatus status = RequestTypeStatus.DRAFT;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
