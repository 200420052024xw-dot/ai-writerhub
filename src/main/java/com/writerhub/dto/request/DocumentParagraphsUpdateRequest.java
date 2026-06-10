
package com.writerhub.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentParagraphsUpdateRequest {

    private List<DocumentParagraphInput> paragraphs;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DocumentParagraphInput {
        private String id;
        private String type;
        private Integer level;
        private String content;
    }
}
