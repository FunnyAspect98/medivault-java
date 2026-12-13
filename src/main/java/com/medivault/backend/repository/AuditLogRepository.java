package com.medivault.backend.repository;

import com.medivault.backend.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    // Your own actions, and actions by others that concern you.
    @Query("select log from AuditLog log join fetch log.user actor where actor.id = :userId "
            + "or log.targetUserId = :userId order by log.occurredAt desc limit 100")
    List<AuditLog> findVisibleTo(@Param("userId") Long userId);
}
