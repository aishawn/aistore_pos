package com.orithos.modules.ai.forecast;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

public final class ForecastDtos {
    private ForecastDtos() { }

    public record Series(long productId, List<LocalDate> dates, List<Double> units,
                         List<Boolean> stockoutFlags, List<Boolean> closedFlags,
                         String selectedModel, String stockoutDataQuality) {
        public Series(long productId, List<LocalDate> dates, List<Double> units, List<Boolean> stockoutFlags) {
            this(productId, dates, units, stockoutFlags, List.of(), null, null);
        }
        public Series(long productId, List<LocalDate> dates, List<Double> units, List<Boolean> stockoutFlags,
                      String selectedModel) {
            this(productId, dates, units, stockoutFlags, List.of(), selectedModel, null);
        }
        public Series(long productId, List<LocalDate> dates, List<Double> units, List<Boolean> stockoutFlags,
                      String selectedModel, String stockoutDataQuality) {
            this(productId, dates, units, stockoutFlags, List.of(), selectedModel, stockoutDataQuality);
        }
    }
    public record Request(long vendorId, long outletId, int horizonDays, String sourceVersion,
                          java.time.LocalDate forecastStartDate, List<Series> series) { }
    public record Point(LocalDate date, double p50, double p80, double p90) { }
    public record Item(long productId, List<Point> forecast, String dataQuality, String confidence,
                       String model, String selectionStatus, String selectionMetric) {
        public Item(long productId, List<Point> forecast, String dataQuality, String confidence) {
            this(productId, forecast, dataQuality, confidence, null, null, null);
        }
    }
    public record Response(String model, String modelVersion, String sourceVersion,
                           int horizonDays, List<Item> items) { }
    public record RevenueResponse(
            @Schema(description = "Selected forecast model.", example = "holts")
            String model,
            @Schema(description = "Forecast model version.")
            String modelVersion,
            @Schema(description = "Source data version.")
            String sourceVersion,
            @Schema(description = "Forecast target, such as revenue.", example = "revenue")
            String target,
            @Schema(description = "Forecast horizon in days.", example = "14")
            int horizonDays,
            @Schema(description = "Forecast points.")
            List<Point> forecast,
            @Schema(description = "Forecast data quality label.", example = "VALID")
            String dataQuality,
            @Schema(description = "Forecast confidence label.", example = "HIGH")
            String confidence,
            @Schema(description = "Model selection status.")
            String selectionStatus,
            @Schema(description = "Metric used to select the model.")
            String selectionMetric) { }
}
