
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
public class DocumentCreateRequest {

    @Builder.Default
    private String title = "无标题文档";

    @Builder.Default
    private String content = "";

    private List<GlossaryEntry> glossary;

    private String language;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GlossaryEntry {
        private String term;
        private String definition;
    }
}
