package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/**
 * Frozen, read-only LightGBM residual model used only by the SKU demand shadow.
 *
 * <p>The compact tree artifact is produced offline from the validated v2
 * walk-forward backtest. It predicts a bounded multiplicative correction to
 * the existing v8 P50. It is never consulted by replenishment suggestions.</p>
 */
@Component
public class SkuDemandShadowModel {
    private static final Logger log = LoggerFactory.getLogger(SkuDemandShadowModel.class);
    public static final String MODEL = "pooled_sku_residual_lgb_v2";
    public static final String VERSION = "sku-residual-lgb-v2.0";
    private static final String RESOURCE = "/ai/sku-demand-shadow-v2.json.gz";
    private static final int EXPECTED_FEATURES = 44;

    private final ObjectMapper mapper;
    private volatile Map<Key, LoadedModel> models;

    public SkuDemandShadowModel(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** Null for an unsupported store/horizon; the shadow then does nothing. */
    public LoadedModel model(long outletId, int horizonDays) {
        return models().get(new Key(outletId, horizonDays));
    }

    public String modelVersion() {
        return VERSION;
    }

    public Set<Long> outletIds() {
        return models().keySet().stream().map(Key::outletId).collect(Collectors.toUnmodifiableSet());
    }

    private Map<Key, LoadedModel> models() {
        Map<Key, LoadedModel> value = models;
        if (value == null) {
            synchronized (this) {
                value = models;
                if (value == null) {
                    value = load();
                    models = value;
                }
            }
        }
        return value;
    }

    private Map<Key, LoadedModel> load() {
        Map<Key, LoadedModel> result = new HashMap<>();
        try (InputStream file = getClass().getResourceAsStream(RESOURCE)) {
            if (file == null) throw new IllegalStateException("Missing shadow model resource " + RESOURCE);
            try (InputStream gzip = new GZIPInputStream(file)) {
                JsonNode root = mapper.readTree(gzip);
                JsonNode featureOrder = root.path("featureOrder");
                if (featureOrder.size() != EXPECTED_FEATURES) {
                    throw new IllegalStateException("Unexpected shadow feature order");
                }
                for (JsonNode model : root.path("models")) {
                    List<Tree> trees = new ArrayList<>();
                    for (JsonNode tree : model.path("trees")) trees.add(Tree.from(tree));
                    int horizon = model.path("horizonDays").asInt();
                    long outlet = model.path("outlet").asLong();
                    LoadedModel loaded = new LoadedModel(outlet, horizon,
                            model.path("correctionLower").asDouble(),
                            model.path("correctionUpper").asDouble(),
                            model.path("blend").asDouble(), List.copyOf(trees));
                    result.put(new Key(outlet, horizon), loaded);
                }
            }
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("Could not load frozen SKU shadow model", error);
        }
        log.info("SKU demand shadow model loaded version={} models={}", VERSION, result.size());
        return Map.copyOf(result);
    }

    public record Correction(double modelMultiplier, double blendedMultiplier) { }

    public static final class LoadedModel {
        private final long outletId;
        private final int horizonDays;
        private final double lower;
        private final double upper;
        private final double blend;
        private final List<Tree> trees;

        LoadedModel(long outletId, int horizonDays, double lower, double upper, double blend, List<Tree> trees) {
            this.outletId = outletId;
            this.horizonDays = horizonDays;
            this.lower = lower;
            this.upper = upper;
            this.blend = blend;
            this.trees = trees;
        }

        public long outletId() { return outletId; }
        public int horizonDays() { return horizonDays; }
        public int treeCount() { return trees.size(); }

        public Correction correction(double[] features) {
            if (features.length != EXPECTED_FEATURES) throw new IllegalArgumentException("Unexpected feature count");
            double raw = 0d;
            for (Tree tree : trees) {
                int node = 0;
                while (tree.feature[node] >= 0) {
                    double value = features[tree.feature[node]];
                    boolean goLeft = Double.isNaN(value) ? tree.defaultLeft[node] : value <= tree.threshold[node];
                    node = goLeft ? tree.left[node] : tree.right[node];
                }
                raw += tree.leaf[node];
            }
            double correction = Math.exp(raw);
            if (!Double.isFinite(correction)) correction = upper;
            double clipped = Math.max(lower, Math.min(upper, correction));
            return new Correction(clipped, 1d + blend * (clipped - 1d));
        }
    }

    private static final class Tree {
        final int[] feature;
        final double[] threshold;
        final double[] leaf;
        final int[] left;
        final int[] right;
        final boolean[] defaultLeft;

        private Tree(int[] feature, double[] threshold, double[] leaf, int[] left, int[] right, boolean[] defaultLeft) {
            this.feature = feature;
            this.threshold = threshold;
            this.leaf = leaf;
            this.left = left;
            this.right = right;
            this.defaultLeft = defaultLeft;
        }

        static Tree from(JsonNode nodes) {
            int size = nodes.size();
            int[] feature = new int[size];
            double[] threshold = new double[size];
            double[] leaf = new double[size];
            int[] left = new int[size];
            int[] right = new int[size];
            boolean[] defaultLeft = new boolean[size];
            for (int i = 0; i < size; i++) {
                JsonNode node = nodes.get(i);
                if (node.has("leaf")) {
                    feature[i] = -1;
                    leaf[i] = node.path("leaf").asDouble();
                } else {
                    feature[i] = node.path("feature").asInt();
                    threshold[i] = node.path("threshold").asDouble();
                    left[i] = node.path("left").asInt();
                    right[i] = node.path("right").asInt();
                    defaultLeft[i] = node.path("defaultLeft").asBoolean(true);
                }
            }
            return new Tree(feature, threshold, leaf, left, right, defaultLeft);
        }
    }

    private record Key(long outletId, int horizonDays) { }
}
