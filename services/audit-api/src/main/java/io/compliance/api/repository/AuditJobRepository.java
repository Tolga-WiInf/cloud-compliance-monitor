package io.compliance.api.repository;

import io.compliance.api.model.AuditJobEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditJobRepository extends JpaRepository<AuditJobEntity, String> {
    List<AuditJobEntity> findTop25ByOrderByRequestedAtDesc();
}
