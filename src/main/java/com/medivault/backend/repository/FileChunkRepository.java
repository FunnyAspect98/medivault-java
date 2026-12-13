package com.medivault.backend.repository;

import com.medivault.backend.model.FileChunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FileChunkRepository extends JpaRepository<FileChunk, Long> {

    List<FileChunk> findAllByStorageNameOrderByPosition(String storageName);

    @Modifying
    @Query("delete from FileChunk chunk where chunk.storageName = :name")
    void deleteByStorageName(@Param("name") String name);
}
