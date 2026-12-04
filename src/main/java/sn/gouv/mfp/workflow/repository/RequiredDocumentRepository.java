package sn.gouv.mfp.workflow.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import sn.gouv.mfp.workflow.domain.request.RequiredDocument;

public interface RequiredDocumentRepository extends JpaRepository<RequiredDocument, UUID> {
    List<RequiredDocument> findByRequestTypeVersionId(UUID requestTypeVersionId);
}
