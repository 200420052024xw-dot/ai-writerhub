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
public class TranslationRequest {

    @NotBlank(message = "翻译文本不能为空")
    private String text;

    @Builder.Default
    private String sourceLang = "auto";

    @NotBlank(message = "目标语言不能为空")
    private String targetLang;

    @Builder.Default
    private String model = "default";

    @NotBlank(message = "API Key不能为空")
    private String apiKey;

    @Builder.Default
    private String baseUrl = "https://api.openai.com/v1";
}
