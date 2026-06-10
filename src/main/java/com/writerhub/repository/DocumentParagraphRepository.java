
package com.writerhub.repository;

import com.writerhub.entity.DocumentParagraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DocumentParagraphRepository extends JpaRepository<DocumentParagraph, String> {
    List<DocumentParagraph> findByDocumentIdOrderByParagraphIndexAsc(String documentId);
    void deleteByDocumentId(String documentId);
}
