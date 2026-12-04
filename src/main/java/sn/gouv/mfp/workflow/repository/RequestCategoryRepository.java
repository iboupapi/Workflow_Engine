package sn.gouv.mfp.workflow.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import sn.gouv.mfp.workflow.domain.request.RequestCategory;

public interface RequestCategoryRepository extends JpaRepository<RequestCategory, UUID> {
    Optional<RequestCategory> findByCode(String code);
}
