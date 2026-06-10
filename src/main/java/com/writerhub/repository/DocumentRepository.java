
package com.writerhub.repository;

import com.writerhub.entity.Document;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DocumentRepository extends JpaRepository<Document, String> {
    List<Document> findByUserIdAndDeletedAtIsNullOrderByLastSavedAtDesc(String userId);
    List<Document> findByUserIdAndDeletedAtIsNotNullOrderByDeletedAtDesc(String userId);
    Optional<Document> findByIdAndUserIdAndDeletedAtIsNull(String id, String userId);
    Optional<Document> findByIdAndUserId(String id, String userId);
}
