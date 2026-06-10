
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
public class DocumentUpdateRequest {

    private String title;
    private String content;
    private List<DocumentCreateRequest.GlossaryEntry> glossary;
    private String language;
}
