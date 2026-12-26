package com.orithos.modules.ai.forecast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pre-registered promotion criteria for SKU v2 shadow (frozen before live observation).
 * Do not relax thresholds after reading forward scores.
 */
public final class SkuDemandShadowPromotionGate {
    public static final String CRITERIA_VERSION = "sku-v2-promotion-gate-2026-12-23";
    /** Roughly eight weekly origins; daily runs accumulate faster. */
    public static final int MIN_SCORED_RUNS_PER_CELL = 8;
    /** Mean bias cap when baseline bias is already worse than this. */
    public static final double MAX_ABS_MEAN_BIAS = 0.20;
    private static final double EPS = 1e-9;
    private static final Set<Long> SUPPORTED_OUTLETS = Set.of(87L, 205L);
    private static final List<Integer> SUPPORTED_HORIZONS = List.of(7, 28);

    private SkuDemandShadowPromotionGate() { }

    public record Criteria(String version, int minScoredRunsPerCell, double maxAbsMeanBias,
                           Set<Long> supportedOutletIds, List<Integer> supportedHorizons) { }

    public record CellEvaluation(long outletId, int horizonDays, int scoredRuns, Double baselineWape,
                                 Double candidateWape, Double baselineBias, Double candidateBias,
                                 boolean sufficientRuns, boolean wapeNotWorseThanBaseline,
                                 boolean biasNotWorseThanBaseline, boolean biasWithinAbsoluteCap,
                                 boolean promoted, List<String> blockers) { }

    public record Evaluation(Criteria criteria, List<CellEvaluation> cells, int requiredCells,
                             int promotedCells, boolean readyForPromotionReview) { }

    public static Criteria frozenCriteria() {
        return new Criteria(CRITERIA_VERSION, MIN_SCORED_RUNS_PER_CELL, MAX_ABS_MEAN_BIAS,
                SUPPORTED_OUTLETS, SUPPORTED_HORIZONS);
    }

    public static Evaluation evaluate(Criteria criteria, List<SkuDemandShadowService.Summary> summaries) {
        Map<String, SkuDemandShadowService.Summary> byCell = new LinkedHashMap<>();
        for (SkuDemandShadowService.Summary row : summaries) {
            if (row == null) continue;
            byCell.put(row.outletId() + "|" + row.horizonDays(), row);
        }
        List<CellEvaluation> cells = new ArrayList<>();
        int promoted = 0;
        for (long outletId : criteria.supportedOutletIds()) {
            for (int horizon : criteria.supportedHorizons()) {
                CellEvaluation cell = evaluateCell(criteria, outletId, horizon,
                        byCell.get(outletId + "|" + horizon));
                cells.add(cell);
                if (cell.promoted()) promoted++;
            }
        }
        cells.sort(Comparator.comparingLong(CellEvaluation::outletId).thenComparingInt(CellEvaluation::horizonDays));
        int required = criteria.supportedOutletIds().size() * criteria.supportedHorizons().size();
        return new Evaluation(criteria, List.copyOf(cells), required, promoted,
                promoted == required && required > 0);
    }

    private static CellEvaluation evaluateCell(Criteria criteria, long outletId, int horizon,
                                               SkuDemandShadowService.Summary summary) {
        List<String> blockers = new ArrayList<>();
        if (summary == null || summary.scoredRuns() <= 0) {
            blockers.add("NO_SCORED_RUNS");
            return new CellEvaluation(outletId, horizon, 0, null, null, null, null,
                    false, false, false, false, false, List.copyOf(blockers));
        }
        boolean sufficient = summary.scoredRuns() >= criteria.minScoredRunsPerCell();
        if (!sufficient) blockers.add("INSUFFICIENT_SCORED_RUNS");
        Double baselineWape = summary.baselineWape();
        Double candidateWape = summary.candidateWape();
        Double baselineBias = summary.baselineBias();
        Double candidateBias = summary.candidateBias();
        if (baselineWape == null || candidateWape == null || baselineBias == null || candidateBias == null) {
            blockers.add("METRICS_PENDING");
            return new CellEvaluation(outletId, horizon, summary.scoredRuns(), baselineWape, candidateWape,
                    baselineBias, candidateBias, sufficient, false, false, false, false, List.copyOf(blockers));
        }
        boolean wapeOk = candidateWape <= baselineWape + EPS;
        if (!wapeOk) blockers.add("WAPE_WORSE_THAN_BASELINE");
        boolean biasOk = Math.abs(candidateBias) <= Math.abs(baselineBias) + EPS;
        if (!biasOk) blockers.add("BIAS_WORSE_THAN_BASELINE");
        boolean capOk = Math.abs(candidateBias) <= criteria.maxAbsMeanBias() + EPS;
        if (!capOk) blockers.add("BIAS_ABOVE_ABSOLUTE_CAP");
        boolean promoted = sufficient && wapeOk && biasOk && capOk;
        return new CellEvaluation(outletId, horizon, summary.scoredRuns(), baselineWape, candidateWape,
                baselineBias, candidateBias, sufficient, wapeOk, biasOk, capOk, promoted, List.copyOf(blockers));
    }
}