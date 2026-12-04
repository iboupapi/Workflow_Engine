package sn.gouv.mfp.workflow.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import sn.gouv.mfp.workflow.domain.definition.MotifRejet;

public interface MotifRejetRepository extends JpaRepository<MotifRejet, UUID> {

    List<MotifRejet> findByActiveTrue();

    Optional<MotifRejet> findByCodeAndActiveTrue(String code);

    /**
     * Motifs actifs visibles pour un circuit donné : les motifs globaux (TOUS),
     * les motifs propres au circuit (CIRCUIT + definition_key) et les motifs
     * de dossier (DOSSIER, sans rattachement à un circuit).
     */
    @Query("""
            SELECT m FROM MotifRejet m
            WHERE m.active = true
              AND (m.portee = sn.gouv.mfp.workflow.domain.definition.MotifRejetPortee.TOUS
                   OR (m.portee = sn.gouv.mfp.workflow.domain.definition.MotifRejetPortee.CIRCUIT
                       AND m.definitionKey = :definitionKey)
                   OR m.portee = sn.gouv.mfp.workflow.domain.definition.MotifRejetPortee.DOSSIER)
            ORDER BY m.libelle
            """)
    List<MotifRejet> findActiveForCircuit(@Param("definitionKey") String definitionKey);
}
