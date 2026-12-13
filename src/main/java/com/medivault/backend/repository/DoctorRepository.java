package com.medivault.backend.repository;

import com.medivault.backend.model.Doctor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {

    Optional<Doctor> findByUserId(Long userId);

    boolean existsByRegistrationNumberIgnoreCase(String registrationNumber);

    // Doctors a patient may choose from, matched on name, specialization or hospital.
    @Query("select d from Doctor d join fetch d.user u where d.status = 'APPROVED' and "
            + "(lower(u.name) like lower(concat('%', :term, '%')) or lower(u.email) like lower(concat('%', :term, '%')) "
            + "or lower(coalesce(d.specialization, '')) like lower(concat('%', :term, '%')) "
            + "or lower(coalesce(d.hospital, '')) like lower(concat('%', :term, '%'))) order by u.name")
    List<Doctor> search(@Param("term") String term);
}
