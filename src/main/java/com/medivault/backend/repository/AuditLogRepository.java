package com.medivault.backend.repository;

import com.medivault.backend.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findAllByOrderByOccurredAtDesc();

    @Query("select log from AuditLog log left join fetch log.actor actor left join fetch log.document document "
            + "left join document.owner owner where actor.id = :userId or owner.id = :userId "
            + "order by log.occurredAt desc limit 100")
    List<AuditLog> findVisibleTo(@Param("userId") Long userId);

    @Modifying
    @Transactional
    @Query("update AuditLog log set log.document = null where log.document.id = :documentId")
    void clearDocumentReference(@Param("documentId") Long documentId);
}
