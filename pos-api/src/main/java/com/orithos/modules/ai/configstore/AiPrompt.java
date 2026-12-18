package com.orithos.modules.ai.configstore;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/** Stored prompt template (classify / respond). */
public class AiPrompt {
    private Long id;
    private String code;
    private String name;
    @Schema(description = "Prompt template content.")
    private String content;
    @Schema(description = "Whether the prompt is enabled.", example = "true")
    private Boolean enabled;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
