package com.orithos.modules.ai.configstore;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/** Whitelisted AI intent definition. */
public class AiIntent {
    @Schema(description = "Intent identifier.", example = "501")
    private Long id;
    @Schema(description = "Stable intent code.", example = "sales_summary")
    private String code;
    @Schema(description = "Intent display name.")
    private String name;
    @Schema(description = "Intent description.")
    private String description;
    @Schema(description = "Prompt guidance for the assistant.")
    private String promptHint;
    @Schema(description = "Default panel opened for the intent.")
    private String defaultPanel;
    @Schema(description = "Default view opened for the intent.")
    private String defaultView;
    @Schema(description = "Whether the intent is enabled.", example = "true")
    private Boolean enabled;
    @Schema(description = "Display sort order.", example = "1")
    private Integer sortOrder;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Last-update timestamp.")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getPromptHint() { return promptHint; }
    public void setPromptHint(String promptHint) { this.promptHint = promptHint; }
    public String getDefaultPanel() { return defaultPanel; }
    public void setDefaultPanel(String defaultPanel) { this.defaultPanel = defaultPanel; }
    public String getDefaultView() { return defaultView; }
    public void setDefaultView(String defaultView) { this.defaultView = defaultView; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
