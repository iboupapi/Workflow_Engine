package sn.gouv.mfp.workflow.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import sn.gouv.mfp.workflow.domain.document.DocumentTemplate;

/** Modèles DOCX des documents finaux, immuables une fois déposés. */
public interface DocumentTemplateRepository extends JpaRepository<DocumentTemplate, UUID> {
}
