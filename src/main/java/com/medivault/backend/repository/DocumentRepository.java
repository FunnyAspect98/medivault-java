package com.medivault.backend.repository;

import com.medivault.backend.model.Document;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface DocumentRepository extends JpaRepository<Document, Long> {

    List<Document> findAllByPatientUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = "doctor.user")
    Optional<Document> findByIdAndPatientUserId(Long id, Long userId);
}
