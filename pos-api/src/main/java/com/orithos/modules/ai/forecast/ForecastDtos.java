package com.orithos.modules.ai.forecast;

import java.time.LocalDate;
import java.util.List;

public final class ForecastDtos {
    private ForecastDtos() { }

    public record Series(long productId, List<LocalDate> dates, List<Double> units,
                         List<Boolean> stockoutFlags, String selectedModel, String stockoutDataQuality) {
        public Series(long productId, List<LocalDate> dates, List<Double> units, List<Boolean> stockoutFlags) {
            this(productId, dates, units, stockoutFlags, null, null);
        }
        public Series(long productId, List<LocalDate> dates, List<Double> units, List<Boolean> stockoutFlags,
                      String selectedModel) {
            this(productId, dates, units, stockoutFlags, selectedModel, null);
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
    public record RevenueResponse(String model, String modelVersion, String sourceVersion, String target,
                                  int horizonDays, List<Point> forecast, String dataQuality, String confidence,
                                  String selectionStatus, String selectionMetric) { }
}
