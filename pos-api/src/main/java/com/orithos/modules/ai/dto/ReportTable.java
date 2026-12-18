package com.orithos.modules.ai.dto;

import java.util.List;
import java.util.Map;

public record ReportTable(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Column names.")
        List<String> columns,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Table rows keyed by column name.")
        List<Map<String, Object>> rows
) {}
