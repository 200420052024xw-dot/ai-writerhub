package com.writerhub.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/markdown")
public class MarkdownController {

    private static final Pattern HEADING_PATTERN = Pattern.compile("^#{1,6}\\s+.+");
    private static final Pattern BOLD_PATTERN = Pattern.compile("\\*\\*.+?\\*\\*");
    private static final Pattern ITALIC_PATTERN = Pattern.compile("(?<!\\*)\\*(?!\\*).+?\\*(?!\\*)");
    private static final Pattern LINK_PATTERN = Pattern.compile("\\[.+?]\\(.+?\\)");
    private static final Pattern CODE_BLOCK_PATTERN = Pattern.compile("```[\\s\\S]*?```");
    private static final Pattern LIST_PATTERN = Pattern.compile("^\\s*[-*+]\\s+.+", Pattern.MULTILINE);
    private static final Pattern NUMBERED_LIST_PATTERN = Pattern.compile("^\\s*\\d+\\.\\s+.+", Pattern.MULTILINE);

    @PostMapping("/detect")
    public ResponseEntity<Map<String, Object>> detect(@RequestBody Map<String, String> body) {
        String content = body.getOrDefault("content", "");
        java.util.List<String> features = new java.util.ArrayList<>();
        int score = 0;

        if (HEADING_PATTERN.matcher(content).find()) { features.add("heading"); score += 3; }
        if (BOLD_PATTERN.matcher(content).find()) { features.add("bold"); score += 1; }
        if (ITALIC_PATTERN.matcher(content).find()) { features.add("italic"); score += 1; }
        if (LINK_PATTERN.matcher(content).find()) { features.add("link"); score += 2; }
        if (CODE_BLOCK_PATTERN.matcher(content).find()) { features.add("code_block"); score += 3; }
        if (LIST_PATTERN.matcher(content).find()) { features.add("list"); score += 2; }
        if (NUMBERED_LIST_PATTERN.matcher(content).find()) { features.add("numbered_list"); score += 2; }

        boolean isMarkdown = score >= 3;

        return ResponseEntity.ok(Map.of(
                "is_markdown", isMarkdown,
                "features", features,
                "score", score
        ));
    }
}
