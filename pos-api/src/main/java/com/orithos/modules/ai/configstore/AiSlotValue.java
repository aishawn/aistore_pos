package com.orithos.modules.ai.configstore;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/** Allowed value for an enum slot (route / view / panel / action). */
public class AiSlotValue {
    @Schema(description = "Slot value identifier.", example = "501")
    private Long id;
    @Schema(description = "Slot code this value belongs to.")
    private String slotCode;
    @Schema(description = "Stable value key.")
    private String valueKey;
    @Schema(description = "Value stored for the slot.")
    private String value;
    @Schema(description = "Display label.")
    private String label;
    @Schema(description = "Whether this value is enabled.", example = "true")
    private Boolean enabled;
    @Schema(description = "Display sort order.", example = "1")
    private Integer sortOrder;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSlotCode() { return slotCode; }
    public void setSlotCode(String slotCode) { this.slotCode = slotCode; }
    public String getValueKey() { return valueKey; }
    public void setValueKey(String valueKey) { this.valueKey = valueKey; }
    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
