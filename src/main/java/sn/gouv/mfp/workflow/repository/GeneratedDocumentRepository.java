package sn.gouv.mfp.workflow.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import sn.gouv.mfp.workflow.domain.document.GeneratedDocument;

public interface GeneratedDocumentRepository extends JpaRepository<GeneratedDocument, UUID> {

    /** Document final d'un dossier (au plus un, V17). */
    Optional<GeneratedDocument> findByInstanceId(UUID instanceId);

    List<GeneratedDocument> findByInstanceIdOrderByCreatedAtDesc(UUID instanceId);

    /** Document par code de vérification (Sprint 8). */
    Optional<GeneratedDocument> findByCodeVerification(String codeVerification);
}
