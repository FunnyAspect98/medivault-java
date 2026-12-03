package com.medivault.backend.repository;

import com.medivault.backend.model.DocumentShare;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface DocumentShareRepository extends JpaRepository<DocumentShare, Long> {
    @Override
    @EntityGraph(attributePaths = {"document", "patient", "recipient"})
    Optional<DocumentShare> findById(Long id);

    @EntityGraph(attributePaths = {"document", "patient", "recipient"})
    Optional<DocumentShare> findByIdAndPatientId(Long id, Long patientId);
    @EntityGraph(attributePaths = {"document", "patient", "recipient"})
    List<DocumentShare> findAllByRecipientIdOrderByConsentedAtDesc(Long recipientId);
    @EntityGraph(attributePaths = {"document", "patient", "recipient"})
    List<DocumentShare> findAllByPatientIdOrderByConsentedAtDesc(Long patientId);
    @EntityGraph(attributePaths = {"document", "document.owner"})
    List<DocumentShare> findAllByDocumentIdAndRecipientIdAndRevokedAtIsNull(Long documentId, Long recipientId);

    @Modifying
    @Transactional
    @Query("delete from DocumentShare share where share.document.id = :documentId")
    void deleteAllByDocumentId(Long documentId);
}
