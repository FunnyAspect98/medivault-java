package com.medivault.backend.repository;

import com.medivault.backend.model.DocumentShare;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

public interface DocumentShareRepository extends JpaRepository<DocumentShare, Long> {
    @Override
    @EntityGraph(attributePaths = {"document", "patient.user", "doctor.user"})
    Optional<DocumentShare> findById(Long id);

    @EntityGraph(attributePaths = {"document", "patient.user", "doctor.user"})
    Optional<DocumentShare> findByIdAndPatientUserId(Long id, Long userId);

    @EntityGraph(attributePaths = {"document", "patient.user", "doctor.user"})
    List<DocumentShare> findAllByDoctorUserIdOrderByGrantedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"document", "patient.user", "doctor.user"})
    List<DocumentShare> findAllByPatientUserIdOrderByGrantedAtDesc(Long userId);

    List<DocumentShare> findAllByDocumentIdAndDoctorUserId(Long documentId, Long userId);

    @Modifying
    @Transactional
    @Query("delete from DocumentShare share where share.document.id = :documentId")
    void deleteAllByDocumentId(Long documentId);
}
