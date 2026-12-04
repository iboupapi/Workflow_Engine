package sn.gouv.mfp.workflow.domain.definition;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Motif de rejet administrable (Sprint 5, BF-16).
 * Remplace les listes de motifs écrites en dur dans le YAML : un motif est défini
 * par un code stable, un libellé affichable et un périmètre d'application
 * (dossier, circuit ou global).
 */
@Entity
@Table(name = "motifs_rejet")
@Getter
@Setter
@NoArgsConstructor
public class MotifRejet {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Code stable utilisé dans l'API (ex. "PIECE_MANQUANTE"). */
    @Column(nullable = false, length = 64)
    private String code;

    /** Libellé affichable à l'agent (ex. "Pièce jointe manquante"). */
    @Column(nullable = false, length = 255)
    private String libelle;

    /** Périmètre d'application du motif. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MotifRejetPortee portee;

    /** Clé du circuit (requis si portee = CIRCUIT, null sinon). */
    @Column(name = "definition_key", length = 128)
    private String definitionKey;

    /** Un motif désactivé n'est plus proposé mais reste lisible dans l'historique. */
    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
