package com.orithos.modules.ai.configstore;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/** Whitelisted slot definition. */
public class AiSlot {
    @Schema(description = "Slot identifier.", example = "501")
    private Long id;
    @Schema(description = "Stable slot code.", example = "product")
    private String code;
    @Schema(description = "Slot display name.")
    private String name;
    @Schema(description = "Slot description.")
    private String description;
    /** string | enum */
    @Schema(description = "Value type: string or enum.", example = "string")
    private String valueType;
    @Schema(description = "Maximum value length.", example = "120")
    private Integer maxLength;
    @Schema(description = "Whether the slot is enabled.", example = "true")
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
    public String getValueType() { return valueType; }
    public void setValueType(String valueType) { this.valueType = valueType; }
    public Integer getMaxLength() { return maxLength; }
    public void setMaxLength(Integer maxLength) { this.maxLength = maxLength; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
