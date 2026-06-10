
package com.writerhub.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentDetail extends DocumentSummary {

    private String content;
    private List<DocumentParagraphDTO> paragraphs;
    private List<GlossaryEntry> glossary;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DocumentParagraphDTO {
        private String id;
        private String documentId;
        private Integer paragraphIndex;
        private String type;
        private Integer level;
        private String content;
        private String contentHash;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GlossaryEntry {
        private String term;
        private String definition;
    }
}
