package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.ReconciliationReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReconciliationReportRepository extends JpaRepository<ReconciliationReport, UUID> {

    Optional<ReconciliationReport> findTopByOrderByCreatedAtDesc();

    Page<ReconciliationReport> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
