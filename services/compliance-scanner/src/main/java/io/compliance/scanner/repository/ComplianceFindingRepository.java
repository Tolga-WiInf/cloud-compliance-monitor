package io.compliance.scanner.repository;

import io.compliance.scanner.model.ComplianceFindingEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ComplianceFindingRepository extends JpaRepository<ComplianceFindingEntity, String> {
    List<ComplianceFindingEntity> findByAuditIdOrderByWorkloadNameAscRuleIdAsc(String auditId);
    void deleteByAuditId(String auditId);
}
