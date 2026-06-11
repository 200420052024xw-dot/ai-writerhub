package com.writerhub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssistantChatRequest {

    @NotBlank(message = "API Key不能为空")
    private String apiKey;

    @NotBlank(message = "Base URL不能为空")
    private String baseUrl;

    @NotBlank(message = "模型不能为空")
    private String model;

    @NotNull(message = "消息不能为空")
    private List<Map<String, String>> messages;
}
