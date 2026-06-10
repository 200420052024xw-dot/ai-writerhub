package com.writerhub.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssistantRequest {

    @NotBlank(message = "问题不能为空")
    private String question;

    private String documentId;

    private String context;

    @Builder.Default
    private String model = "default";

    @NotBlank(message = "API Key不能为空")
    private String apiKey;

    @Builder.Default
    private String baseUrl = "https://api.openai.com/v1";

    private String systemPrompt;
}
