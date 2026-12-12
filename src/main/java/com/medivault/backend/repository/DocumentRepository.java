package com.medivault.backend.repository;

import com.medivault.backend.model.Document;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentRepository extends JpaRepository<Document, Long> {

    java.util.List<Document> findAllByOwnerIdOrderByDocumentDateDesc(Long ownerId);

    java.util.Optional<Document> findByIdAndOwnerId(Long id, Long ownerId);
}
