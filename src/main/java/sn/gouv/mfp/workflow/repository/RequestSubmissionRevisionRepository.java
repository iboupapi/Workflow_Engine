package sn.gouv.mfp.workflow.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import sn.gouv.mfp.workflow.domain.request.RequestSubmissionRevision;

/** FRM-04 : historique des révisions d'une demande, lu dans l'ordre des versions. */
public interface RequestSubmissionRevisionRepository
        extends JpaRepository<RequestSubmissionRevision, UUID> {

    List<RequestSubmissionRevision> findBySubmissionIdOrderByVersionAsc(UUID submissionId);

    /** Dernière version connue : sert à numéroter la suivante (append-only). */
    Optional<RequestSubmissionRevision> findFirstBySubmissionIdOrderByVersionDesc(UUID submissionId);
}
