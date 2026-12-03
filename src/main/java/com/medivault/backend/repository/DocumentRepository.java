package com.medivault.backend.repository;

import com.medivault.backend.model.Document;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

public interface DocumentRepository extends JpaRepository<Document, Long> {

    java.util.List<Document> findAllByOwnerIdOrderByDocumentDateDesc(Long ownerId);

    @EntityGraph(attributePaths = "owner")
    java.util.Optional<Document> findByIdAndOwnerId(Long id, Long ownerId);
}
