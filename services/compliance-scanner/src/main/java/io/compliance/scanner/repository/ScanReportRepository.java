package io.compliance.scanner.repository;

import io.compliance.scanner.model.ScanReportEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScanReportRepository extends JpaRepository<ScanReportEntity, String> {
}
