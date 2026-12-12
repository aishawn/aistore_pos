package com.orithos.modules.product;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Derives the searchable identity of a POS product name for competitor collection.
 *
 * <p>The collector no longer searches once per SKU. It searches once per <em>family</em>
 * (brand + series) and reuses the whole result page for every SKU in that family, so the
 * family key has to be stable, packaging-free and shared by the POS and the collector.
 * This class is the single source of truth for it; the collector derives a narrower or
 * wider search term by trimming or extending the returned tokens.</p>
 */
public final class CompetitorNameKeys {
    /** Applied longest-first so a shorter abbreviation cannot eat a longer phrase. */
    private static final List<String[]> EXPANSIONS = List.of(
            new String[]{"\\bCORONA MEXICAN\\b", "CORONA EXTRA"},
            new String[]{"\\bSUNTORY\\s*-?\\s*196\\b", "SUNTORY 196"},
            new String[]{"\\bGRT NTH\\b", "GREAT NORTHERN"},
            new String[]{"\\bVIC BITTER\\b", "VICTORIA BITTER"},
            new String[]{"\\bSUPER\\s?CRISP\\b", "SUPER CRISP"},
            new String[]{"\\bSUP/CRISP\\b", "SUPER CRISP"},
            new String[]{"\\bVB\\b", "VICTORIA BITTER"},
            new String[]{"\\bSPK\\b", "SPARKLING"},
            new String[]{"\\bSTONE\\s*&\\s*WOOD\\b", "STONE AND WOOD"});

    private static final Pattern[] STRIP = {
            Pattern.compile("\\bNCO\\b"),
            Pattern.compile("\\bFP\\s?[\\d.]+%"),
            Pattern.compile("\\b\\d+(?:\\.\\d+)?%"),
            Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s*(?:ML|MILLILITRES?|MILLILITERS?)\\b"),
            Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s*L(?:ITRES?|ITERS?)?\\b"),
            Pattern.compile("(?<![A-Z])(?:STUBBIES?|CANS?|BOTTLES?|BTL|BOT|PACKS?|CASES?|CTNS?|CARTONS?|EACH|EA|PK|PKS)(?![A-Z])"),
            Pattern.compile("[^A-Z0-9 &]+"),
            Pattern.compile("(?<= )[A-Z](?= )"),
            Pattern.compile("\\s+")
    };

    private CompetitorNameKeys() {
    }

    /**
     * Brand and series with volume, packaging and promo noise removed, e.g.
     * {@code "VB 375ML CAN 24PK"} becomes {@code "VICTORIA BITTER"} and
     * {@code "PENFOLDS BIN 389 750ML"} becomes {@code "PENFOLDS BIN 389"}.
     */
    public static String queryName(String name) {
        if (name == null || name.isBlank()) return "";
        String value = " " + name.toUpperCase(Locale.ROOT) + " ";
        for (String[] fix : EXPANSIONS) {
            value = value.replaceAll(fix[0], " " + fix[1] + " ");
        }
        for (Pattern pattern : STRIP) {
            value = pattern.matcher(value).replaceAll(" ");
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    /** The brand-plus-series prefix that a single competitor search should cover. */
    public static String familyKey(String name) {
        return prefix(queryName(name), 2);
    }

    /** Words that join a brand without being one, e.g. Stone <em>and</em> Wood. */
    private static final List<String> CONNECTORS = List.of("AND", "OF", "THE", "DE", "DU", "LA");

    /** First {@code depth} brand words of the cleaned name, keeping connectors between them. */
    public static String prefix(String queryName, int depth) {
        if (queryName == null || queryName.isBlank() || depth < 1) return "";
        String[] tokens = queryName.trim().split(" ");
        List<String> kept = new java.util.ArrayList<>();
        int meaningful = 0;
        for (String token : tokens) {
            boolean connector = CONNECTORS.contains(token);
            if (!connector) {
                if (meaningful >= depth) break;
                meaningful++;
            } else if (meaningful == 0) {
                continue;
            }
            kept.add(token);
        }
        // Narrowing to one word must not leave "STONE AND" behind.
        while (!kept.isEmpty() && CONNECTORS.contains(kept.get(kept.size() - 1))) {
            kept.remove(kept.size() - 1);
        }
        return String.join(" ", kept);
    }
}
