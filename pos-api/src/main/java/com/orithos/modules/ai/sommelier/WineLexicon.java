package com.orithos.modules.ai.sommelier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Maps product names / categories onto a structured wine profile.
 * No vector search — liquor SKUs are matched by varietal lexicon + category.
 */
public final class WineLexicon {

    private WineLexicon() {}

    private static final Pattern NON_LETTER = Pattern.compile("[^a-z0-9]+");
    private static final Pattern WEIGHT_PACKAGE = Pattern.compile(
            "(?i)(?:\\b\\d+(?:[.,]\\d+)?\\s*(?:mg|g(?:m)?|grams?|kg|kilograms?|oz|ounces?|lbs?|pounds?)\\b|\\d+(?:[.,]\\d+)?\\s*(?:毫克|克|千克|公斤))"
    );
    private static final Pattern VINTAGE_PATTERN = Pattern.compile("(19|20)\\d{2}");
    private static final Pattern P_GRIGIO = Pattern.compile("\\bp\\s+grigio\\b");
    private static final Pattern P_GRIS = Pattern.compile("\\bp\\s+gris\\b");
    private static final Pattern P_GRI = Pattern.compile("\\bp\\s+gri\\w*");
    private static final Pattern P_NOIR = Pattern.compile("\\bp\\s+noir\\b");
    private static final Pattern P_BLANC = Pattern.compile("\\bp\\s+blanc\\b");
    private static final Pattern S_BLANC = Pattern.compile("\\bs\\s+blanc\\b");
    private static final Pattern CAB_SAUV = Pattern.compile("\\bcab\\s+sau?\\w*");
    private static final Pattern CAB_MERL = Pattern.compile("\\bcab\\s+merl\\w*");
    private static final Pattern S_B = Pattern.compile("\\bs\\s+b\\b");
    private static final Pattern SHIRAZ_CAB = Pattern.compile("\\bshiraz\\s+cab\\w*");
    /**
     * Every key passed to containsAny/containsToken is a fixed vocabulary term, so
     * caching its normalized form is bounded and removes repeated diacritic and
     * abbreviation work from the per-product classification path.
     */
    private static final Map<String, String> NORMALIZED_TERMS = new ConcurrentHashMap<>();
    private static final String[] FOOD_CATEGORY_TERMS = {
            "food", "grocery", "groceries", "biscuit", "bakery", "snack", "confection", "sweet",
            "chocolate", "candy", "chip", "crisp", "nut", "dairy", "milk", "cheese", "deli",
            "soft drink", "soft drinks", "water"
    };
    private static final String[] NON_WINE_TERMS = {
            "beer", "ale", "lager", "ipa", "stout", "cider", "vodka", "rum", "whisky", "whiskey", "gin",
            "tequila", "brandy", "liqueur", "limoncello", "vermouth", "schnapps", "sake", "soju", "mezcal",
            "bourbon", "scotch", "cognac", "armagnac"
    };

    private record Varietal(
            String key,
            String wineType,
            String label,
            double dryness,
            double body,
            double fruitiness,
            double oak,
            double tannin,
            List<String> aroma,
            List<String> palate,
            List<String> food,
            String finish
    ) {}

    private static final List<Varietal> VARIETALS = List.of(
            v("cabernet sauvignon", "red", "Cabernet Sauvignon", 0.90, 0.88, 0.55, 0.70, 0.80,
                    List.of("Blackcurrant", "Oak", "Vanilla"),
                    List.of("Dry", "Full Body", "Structured"),
                    List.of("steak", "lamb", "bbq", "grilled_meat"),
                    "Long, structured finish"),
            v("cabernet", "red", "Cabernet Sauvignon", 0.90, 0.88, 0.55, 0.70, 0.80,
                    List.of("Blackcurrant", "Oak", "Vanilla"),
                    List.of("Dry", "Full Body", "Structured"),
                    List.of("steak", "lamb", "bbq", "grilled_meat"),
                    "Long, structured finish"),
            v("pinot noir", "red", "Pinot Noir", 0.70, 0.45, 0.65, 0.35, 0.40,
                    List.of("Cherry", "Berry", "Earth"),
                    List.of("Dry", "Light-Medium", "Silky"),
                    List.of("chicken", "fish", "pasta", "cheese"),
                    "Elegant, lingering finish"),
            v("shiraz", "red", "Shiraz", 0.85, 0.90, 0.70, 0.65, 0.72,
                    List.of("Plum", "Spice", "Oak"),
                    List.of("Dry", "Full Body", "Rich"),
                    List.of("steak", "lamb", "bbq", "grilled_meat"),
                    "Long, spicy finish"),
            v("syrah", "red", "Shiraz", 0.85, 0.90, 0.70, 0.65, 0.72,
                    List.of("Plum", "Spice", "Oak"),
                    List.of("Dry", "Full Body", "Rich"),
                    List.of("steak", "lamb", "bbq", "grilled_meat"),
                    "Long, spicy finish"),
            v("malbec", "red", "Malbec", 0.82, 0.85, 0.72, 0.55, 0.68,
                    List.of("Dark Fruit", "Plum", "Spice"),
                    List.of("Dry", "Full Body", "Smooth"),
                    List.of("steak", "bbq", "grilled_meat"),
                    "Rich dark-fruit finish"),
            v("merlot", "red", "Merlot", 0.75, 0.70, 0.75, 0.50, 0.50,
                    List.of("Plum", "Cherry", "Soft Oak"),
                    List.of("Dry", "Medium-Full", "Smooth"),
                    List.of("pasta", "chicken", "steak", "cheese"),
                    "Soft, approachable finish"),
            v("grenache", "red", "Grenache", 0.70, 0.65, 0.80, 0.40, 0.45,
                    List.of("Berry", "Spice"),
                    List.of("Dry", "Medium", "Fruit-forward"),
                    List.of("bbq", "spicy", "asian", "pizza"),
                    "Juicy, spicy finish"),
            v("tempranillo", "red", "Tempranillo", 0.80, 0.75, 0.60, 0.55, 0.65,
                    List.of("Cherry", "Leather", "Oak"),
                    List.of("Dry", "Medium-Full", "Structured"),
                    List.of("steak", "lamb", "spicy"),
                    "Savoury, oaky finish"),
            v("sangiovese", "red", "Sangiovese", 0.82, 0.65, 0.55, 0.35, 0.60,
                    List.of("Cherry", "Herb"),
                    List.of("Dry", "Medium", "Savoury"),
                    List.of("pasta", "pizza", "cheese"),
                    "Bright, savoury finish"),
            v("chardonnay", "white", "Chardonnay", 0.65, 0.70, 0.55, 0.60, 0.10,
                    List.of("Citrus", "Oak", "Vanilla"),
                    List.of("Dry", "Medium-Full", "Rich"),
                    List.of("chicken", "pasta", "cheese", "fish"),
                    "Creamy, oak-tinged finish"),
            v("sauvignon blanc", "white", "Sauvignon Blanc", 0.80, 0.35, 0.70, 0.05, 0.05,
                    List.of("Citrus", "Herb", "Tropical"),
                    List.of("Dry", "Light", "Crisp"),
                    List.of("fish", "seafood", "chicken"),
                    "Crisp, zesty finish"),
            v("riesling", "white", "Riesling", 0.45, 0.35, 0.75, 0.05, 0.05,
                    List.of("Citrus", "Floral", "Stone Fruit"),
                    List.of("Off-dry", "Light", "Aromatic"),
                    List.of("spicy", "asian", "seafood"),
                    "Bright, lingering acidity"),
            v("pinot grigio", "white", "Pinot Grigio", 0.75, 0.40, 0.55, 0.05, 0.05,
                    List.of("Citrus", "Pear"),
                    List.of("Dry", "Light", "Crisp"),
                    List.of("fish", "seafood", "pasta"),
                    "Clean, fresh finish"),
            v("pinot gris", "white", "Pinot Gris", 0.70, 0.45, 0.60, 0.10, 0.05,
                    List.of("Pear", "Spice"),
                    List.of("Dry", "Light-Medium", "Textured"),
                    List.of("fish", "chicken", "pasta"),
                    "Soft, rounded finish"),
            v("moscato", "white", "Moscato", 0.20, 0.30, 0.90, 0.00, 0.00,
                    List.of("Floral", "Grape", "Peach"),
                    List.of("Sweet", "Light", "Fruity"),
                    List.of("dessert", "cheese", "party"),
                    "Sweet, fragrant finish"),
            v("prosecco", "sparkling", "Prosecco", 0.55, 0.40, 0.70, 0.00, 0.05,
                    List.of("Apple", "Pear", "Floral"),
                    List.of("Off-dry", "Light", "Fizzy"),
                    List.of("seafood", "party", "gift"),
                    "Fresh, bubbly finish"),
            v("champagne", "champagne", "Champagne", 0.75, 0.50, 0.50, 0.15, 0.05,
                    List.of("Brioche", "Citrus", "Apple"),
                    List.of("Dry", "Medium", "Fine mousse"),
                    List.of("seafood", "gift", "special"),
                    "Fine, lingering bubbles"),
            v("sparkling", "sparkling", "Sparkling", 0.60, 0.40, 0.65, 0.00, 0.05,
                    List.of("Citrus", "Apple"),
                    List.of("Dry", "Light", "Fizzy"),
                    List.of("seafood", "party", "gift"),
                    "Crisp sparkling finish"),
            v("brut", "sparkling", "Sparkling", 0.80, 0.45, 0.50, 0.05, 0.05,
                    List.of("Citrus", "Apple"),
                    List.of("Dry", "Light-Medium", "Crisp"),
                    List.of("seafood", "party", "gift"),
                    "Dry, clean bubbles"),
            v("rose", "rose", "Rosé", 0.65, 0.40, 0.70, 0.10, 0.15,
                    List.of("Strawberry", "Citrus"),
                    List.of("Dry", "Light", "Fresh"),
                    List.of("seafood", "chicken", "party", "bbq"),
                    "Fresh berry finish"),
            v("rosé", "rose", "Rosé", 0.65, 0.40, 0.70, 0.10, 0.15,
                    List.of("Strawberry", "Citrus"),
                    List.of("Dry", "Light", "Fresh"),
                    List.of("seafood", "chicken", "party", "bbq"),
                    "Fresh berry finish"),
            v("port", "fortified", "Port", 0.25, 0.92, 0.85, 0.70, 0.40,
                    List.of("Dried Fruit", "Spice", "Oak"),
                    List.of("Sweet", "Full Body", "Rich"),
                    List.of("dessert", "cheese"),
                    "Lush, warming finish"),
            v("sherry", "fortified", "Sherry", 0.55, 0.80, 0.45, 0.50, 0.25,
                    List.of("Nut", "Oak"),
                    List.of("Dry-to-sweet", "Full", "Oxidative"),
                    List.of("cheese"),
                    "Nutty, lingering finish"),
            // ---- Blends: longer keys win in matchVarietal, so they override the single-varietal entries.
            v("cabernet merlot", "red", "Cabernet Merlot", 0.82, 0.78, 0.66, 0.60, 0.65,
                    List.of("Blackcurrant", "Plum", "Oak"),
                    List.of("Dry", "Medium-Full", "Smooth"),
                    List.of("steak", "pasta", "cheese"),
                    "Soft, rounded finish"),
            v("shiraz cabernet", "red", "Shiraz Cabernet", 0.88, 0.89, 0.62, 0.68, 0.76,
                    List.of("Plum", "Blackcurrant", "Spice"),
                    List.of("Dry", "Full Body", "Structured"),
                    List.of("steak", "lamb", "bbq"),
                    "Long, structured finish"),
            v("shiraz viognier", "red", "Shiraz Viognier", 0.84, 0.86, 0.74, 0.62, 0.70,
                    List.of("Plum", "Apricot", "Spice"),
                    List.of("Dry", "Full Body", "Aromatic"),
                    List.of("lamb", "bbq", "asian"),
                    "Perfumed, spicy finish"),
            v("gsm", "red", "Grenache Shiraz Mourvèdre", 0.78, 0.74, 0.78, 0.42, 0.52,
                    List.of("Berry", "Plum", "Spice"),
                    List.of("Dry", "Medium-Full", "Juicy"),
                    List.of("bbq", "lamb", "pizza"),
                    "Juicy, spicy finish"),
            v("semillon sauvignon", "white", "Semillon Sauvignon Blanc", 0.79, 0.42, 0.62, 0.08, 0.05,
                    List.of("Citrus", "Grass", "Tropical"),
                    List.of("Dry", "Light-Medium", "Crisp"),
                    List.of("seafood", "fish", "chicken"),
                    "Crisp, zesty finish"),
            // ---- Reds
            v("nebbiolo", "red", "Nebbiolo", 0.88, 0.78, 0.50, 0.40, 0.85,
                    List.of("Rose", "Tar", "Cherry"),
                    List.of("Dry", "Full Body", "Tannic"),
                    List.of("steak", "pasta", "cheese"),
                    "Firm, savoury tannins"),
            v("barbera", "red", "Barbera", 0.82, 0.60, 0.70, 0.30, 0.45,
                    List.of("Cherry", "Plum"),
                    List.of("Dry", "Medium", "Juicy"),
                    List.of("pasta", "pizza", "tomato"),
                    "Bright, juicy finish"),
            v("montepulciano", "red", "Montepulciano", 0.80, 0.65, 0.65, 0.30, 0.55,
                    List.of("Dark Cherry", "Herb"),
                    List.of("Dry", "Medium", "Smooth"),
                    List.of("pasta", "pizza", "lamb"),
                    "Soft, earthy finish"),
            v("primitivo", "red", "Primitivo", 0.85, 0.85, 0.80, 0.45, 0.60,
                    List.of("Plum", "Jam", "Spice"),
                    List.of("Dry", "Full Body", "Rich"),
                    List.of("bbq", "steak", "pizza"),
                    "Ripe, generous finish"),
            v("zinfandel", "red", "Zinfandel", 0.82, 0.85, 0.82, 0.50, 0.58,
                    List.of("Berry Jam", "Pepper"),
                    List.of("Dry", "Full Body", "Bold"),
                    List.of("bbq", "steak", "pizza"),
                    "Bold, spicy finish"),
            v("gamay", "red", "Gamay", 0.72, 0.35, 0.80, 0.15, 0.25,
                    List.of("Cherry", "Banana"),
                    List.of("Dry", "Light", "Juicy"),
                    List.of("chicken", "cheese"),
                    "Light, juicy finish"),
            v("cabernet franc", "red", "Cabernet Franc", 0.85, 0.60, 0.60, 0.35, 0.55,
                    List.of("Raspberry", "Herb", "Pepper"),
                    List.of("Dry", "Medium", "Fresh"),
                    List.of("lamb", "chicken", "cheese"),
                    "Leafy, fresh finish"),
            v("petit verdot", "red", "Petit Verdot", 0.88, 0.85, 0.65, 0.60, 0.85,
                    List.of("Violet", "Dark Fruit", "Spice"),
                    List.of("Dry", "Full Body", "Tannic"),
                    List.of("steak", "lamb"),
                    "Dense, tannic finish"),
            v("mourvedre", "red", "Mourvèdre", 0.82, 0.80, 0.65, 0.45, 0.65,
                    List.of("Dark Fruit", "Earth", "Spice"),
                    List.of("Dry", "Full Body", "Savoury"),
                    List.of("lamb", "bbq", "steak"),
                    "Earthy, meaty finish"),
            v("mataro", "red", "Mourvèdre", 0.82, 0.80, 0.65, 0.45, 0.65,
                    List.of("Dark Fruit", "Earth", "Spice"),
                    List.of("Dry", "Full Body", "Savoury"),
                    List.of("lamb", "bbq", "steak"),
                    "Earthy, meaty finish"),
            v("cinsault", "red", "Cinsault", 0.70, 0.35, 0.78, 0.10, 0.25,
                    List.of("Red Berry", "Floral"),
                    List.of("Dry", "Light", "Fresh"),
                    List.of("chicken", "cheese"),
                    "Light, fragrant finish"),
            v("carignan", "red", "Carignan", 0.78, 0.65, 0.75, 0.30, 0.55,
                    List.of("Dark Berry", "Herb"),
                    List.of("Dry", "Medium-Full", "Rustic"),
                    List.of("bbq", "lamb", "pizza"),
                    "Rustic, savoury finish"),
            v("aglianico", "red", "Aglianico", 0.85, 0.85, 0.55, 0.40, 0.85,
                    List.of("Dark Cherry", "Tar"),
                    List.of("Dry", "Full Body", "Tannic"),
                    List.of("steak", "lamb", "cheese"),
                    "Deep, tannic finish"),
            v("nero d avola", "red", "Nero d'Avola", 0.80, 0.70, 0.70, 0.30, 0.50,
                    List.of("Plum", "Herb", "Spice"),
                    List.of("Dry", "Medium-Full", "Smooth"),
                    List.of("pasta", "pizza", "lamb"),
                    "Warm, generous finish"),
            v("dolcetto", "red", "Dolcetto", 0.75, 0.55, 0.70, 0.20, 0.40,
                    List.of("Blackberry", "Almond"),
                    List.of("Dry", "Medium", "Soft"),
                    List.of("pasta", "pizza"),
                    "Soft, almond finish"),
            // Brown Brothers Tarango is a sweet red, not a generic dry red. Without
            // this style entry "sweet red" returned dry Cabernet and the generic
            // fallback classified it as a full-bodied steak wine.
            v("tarrango", "red", "Tarango", 0.25, 0.55, 0.85, 0.10, 0.25,
                    List.of("Red Berry", "Sweet Spice"),
                    List.of("Sweet", "Medium", "Fruity"),
                    List.of("dessert", "party"),
                    "Sweet, fruity finish"),
            v("lagrein", "red", "Lagrein", 0.80, 0.75, 0.65, 0.35, 0.60,
                    List.of("Dark Berry", "Violet"),
                    List.of("Dry", "Medium-Full", "Structured"),
                    List.of("steak", "cheese"),
                    "Structured, deep finish"),
            v("blaufrankisch", "red", "Blaufränkisch", 0.82, 0.65, 0.65, 0.35, 0.55,
                    List.of("Sour Cherry", "Pepper"),
                    List.of("Dry", "Medium", "Spicy"),
                    List.of("lamb", "chicken", "spicy"),
                    "Peppery, fresh finish"),
            v("touriga", "red", "Touriga Nacional", 0.85, 0.85, 0.75, 0.55, 0.75,
                    List.of("Violet", "Dark Fruit"),
                    List.of("Dry", "Full Body", "Rich"),
                    List.of("steak", "bbq", "cheese"),
                    "Rich, floral finish"),
            v("mencia", "red", "Mencía", 0.78, 0.55, 0.72, 0.25, 0.45,
                    List.of("Red Berry", "Herb"),
                    List.of("Dry", "Medium", "Fresh"),
                    List.of("chicken", "lamb", "cheese"),
                    "Fresh, herbal finish"),
            // ---- Whites
            v("semillon", "white", "Semillon", 0.78, 0.50, 0.55, 0.15, 0.05,
                    List.of("Citrus", "Grass", "Honey"),
                    List.of("Dry", "Medium", "Textured"),
                    List.of("seafood", "fish", "chicken"),
                    "Waxy, citrus finish"),
            v("verdelho", "white", "Verdelho", 0.60, 0.55, 0.75, 0.15, 0.05,
                    List.of("Tropical", "Citrus"),
                    List.of("Off-dry", "Medium", "Tropical"),
                    List.of("spicy", "seafood", "chicken"),
                    "Tropical, soft finish"),
            v("albarino", "white", "Albariño", 0.80, 0.40, 0.70, 0.05, 0.05,
                    List.of("Citrus", "Stone Fruit"),
                    List.of("Dry", "Light", "Crisp"),
                    List.of("seafood", "fish"),
                    "Saline, crisp finish"),
            v("gruner veltliner", "white", "Grüner Veltliner", 0.82, 0.40, 0.55, 0.05, 0.05,
                    List.of("White Pepper", "Citrus", "Herb"),
                    List.of("Dry", "Light", "Peppery"),
                    List.of("asian", "seafood"),
                    "Peppery, crisp finish"),
            v("chenin blanc", "white", "Chenin Blanc", 0.55, 0.50, 0.70, 0.20, 0.05,
                    List.of("Quince", "Honey", "Citrus"),
                    List.of("Off-dry", "Medium", "Textured"),
                    List.of("chicken", "spicy", "seafood"),
                    "Layered, waxy finish"),
            v("viognier", "white", "Viognier", 0.60, 0.60, 0.80, 0.20, 0.05,
                    List.of("Apricot", "Floral"),
                    List.of("Dry", "Medium-Full", "Aromatic"),
                    List.of("chicken", "spicy", "asian"),
                    "Perfumed, rich finish"),
            v("gewurztraminer", "white", "Gewürztraminer", 0.45, 0.55, 0.80, 0.05, 0.05,
                    List.of("Lychee", "Rose", "Spice"),
                    List.of("Off-dry", "Medium", "Aromatic"),
                    List.of("spicy", "asian", "cheese"),
                    "Exotic, aromatic finish"),
            v("fiano", "white", "Fiano", 0.78, 0.50, 0.60, 0.10, 0.05,
                    List.of("Citrus", "Honey", "Herb"),
                    List.of("Dry", "Medium", "Textured"),
                    List.of("seafood", "chicken", "pasta"),
                    "Textured, savoury finish"),
            v("vermentino", "white", "Vermentino", 0.80, 0.40, 0.65, 0.05, 0.05,
                    List.of("Citrus", "Herb", "Saline"),
                    List.of("Dry", "Light", "Fresh"),
                    List.of("seafood", "fish"),
                    "Fresh, saline finish"),
            v("arneis", "white", "Arneis", 0.72, 0.45, 0.65, 0.10, 0.05,
                    List.of("Pear", "Almond"),
                    List.of("Dry", "Medium", "Soft"),
                    List.of("seafood", "pasta"),
                    "Almond-tinged finish"),
            v("colombard", "white", "Colombard", 0.82, 0.35, 0.65, 0.05, 0.05,
                    List.of("Citrus", "Grass"),
                    List.of("Dry", "Light", "Crisp"),
                    List.of("seafood", "fish"),
                    "Crisp, light finish"),
            v("pinot blanc", "white", "Pinot Blanc", 0.75, 0.45, 0.55, 0.10, 0.05,
                    List.of("Pear", "Citrus"),
                    List.of("Dry", "Light-Medium", "Soft"),
                    List.of("seafood", "chicken"),
                    "Soft, rounded finish"),
            v("savagnin", "white", "Savagnin", 0.85, 0.50, 0.50, 0.25, 0.05,
                    List.of("Walnut", "Citrus"),
                    List.of("Dry", "Medium", "Oxidative"),
                    List.of("cheese", "chicken"),
                    "Nutty, savoury finish"),
            v("verdejo", "white", "Verdejo", 0.82, 0.40, 0.65, 0.05, 0.05,
                    List.of("Citrus", "Herb"),
                    List.of("Dry", "Light", "Crisp"),
                    List.of("seafood", "fish"),
                    "Crisp, herbal finish"),
            v("marsanne", "white", "Marsanne", 0.70, 0.60, 0.65, 0.20, 0.05,
                    List.of("Stone Fruit", "Honey"),
                    List.of("Dry", "Medium-Full", "Textured"),
                    List.of("chicken", "seafood", "cheese"),
                    "Rich, waxy finish"),
            v("roussanne", "white", "Roussanne", 0.70, 0.60, 0.70, 0.20, 0.05,
                    List.of("Apricot", "Herb"),
                    List.of("Dry", "Medium-Full", "Textured"),
                    List.of("chicken", "seafood"),
                    "Textured, herbal finish"),
            // ---- Sparkling styles (distinct from the generic "sparkling" key)
            v("cava", "sparkling", "Cava", 0.80, 0.40, 0.60, 0.05, 0.05,
                    List.of("Citrus", "Bread"),
                    List.of("Dry", "Light", "Fizzy"),
                    List.of("seafood", "party", "gift"),
                    "Dry, fresh bubbles"),
            v("cremant", "sparkling", "Crémant", 0.78, 0.45, 0.55, 0.10, 0.05,
                    List.of("Apple", "Brioche"),
                    List.of("Dry", "Medium", "Fine mousse"),
                    List.of("seafood", "gift", "party"),
                    "Fine, creamy bubbles"),
            v("pet nat", "sparkling", "Pét-Nat", 0.65, 0.40, 0.70, 0.05, 0.05,
                    List.of("Apple", "Yeast"),
                    List.of("Dry", "Light", "Cloudy"),
                    List.of("party", "seafood"),
                    "Funky, cloudy finish"),
            v("sekt", "sparkling", "Sekt", 0.78, 0.42, 0.60, 0.05, 0.05,
                    List.of("Apple", "Citrus"),
                    List.of("Dry", "Light", "Fizzy"),
                    List.of("party", "seafood", "gift"),
                    "Crisp sparkling finish"),
            // ---- Skin-contact / orange wine
            v("orange wine", "orange", "Orange Wine", 0.70, 0.55, 0.70, 0.10, 0.30,
                    List.of("Orange Peel", "Tea", "Apricot"),
                    List.of("Dry", "Medium", "Textured"),
                    List.of("asian", "spicy", "cheese"),
                    "Textured, bitter-edge finish"),
            v("skin contact", "orange", "Skin Contact", 0.70, 0.55, 0.70, 0.10, 0.30,
                    List.of("Orange Peel", "Tea"),
                    List.of("Dry", "Medium", "Textured"),
                    List.of("asian", "spicy", "cheese"),
                    "Textured, bitter-edge finish"),
            // ---- Sweet styles stay "white" so existing white filters keep working.
            v("sauternes", "white", "Sauternes", 0.15, 0.55, 0.85, 0.25, 0.05,
                    List.of("Honey", "Apricot", "Botrytis"),
                    List.of("Sweet", "Medium-Full", "Lush"),
                    List.of("dessert", "cheese"),
                    "Honeyed, lingering finish"),
            v("tokay", "white", "Tokay", 0.15, 0.60, 0.85, 0.20, 0.05,
                    List.of("Honey", "Orange Peel"),
                    List.of("Sweet", "Full", "Lush"),
                    List.of("dessert", "cheese"),
                    "Sweet, honeyed finish"),
            v("ice wine", "white", "Ice Wine", 0.10, 0.50, 0.88, 0.10, 0.05,
                    List.of("Honey", "Peach"),
                    List.of("Sweet", "Medium", "Luscious"),
                    List.of("dessert"),
                    "Concentrated, sweet finish")
    );

    private static Varietal v(String key, String wineType, String label,
                              double dryness, double body, double fruitiness, double oak, double tannin,
                              List<String> aroma, List<String> palate, List<String> food, String finish) {
        return new Varietal(key, wineType, label, dryness, body, fruitiness, oak, tannin, aroma, palate, food, finish);
    }

    /**
     * Classification flags for one catalogue row. Computing them together avoids
     * normalizing and scanning the same product name several times per row while
     * keeping {@link #looksLikeWine}, {@link #isKnownNonWine} and
     * {@link #isWeightPackaged} behaviour identical for single-row callers.
     */
    public record WineSignals(boolean weightPackaged, boolean knownNonWine, boolean looksLikeWine) {}

    public static WineSignals wineSignals(String name, String categoryName, String familyName) {
        String rawName = nullToEmpty(name);
        String rawCategory = nullToEmpty(categoryName);
        String rawFamily = nullToEmpty(familyName);
        String normalizedName = normalize(rawName);
        String categoryBlob = blob(rawCategory, rawFamily);
        boolean weightPackaged = WEIGHT_PACKAGE.matcher(rawName + " " + rawCategory + " " + rawFamily).find();
        Varietal hit = matchNormalizedVarietal(normalizedName);
        boolean nameNonWine = containsToken(normalizedName, NON_WINE_TERMS);
        boolean categoryFood = containsToken(categoryBlob, FOOD_CATEGORY_TERMS);
        boolean knownNonWine = nameNonWine || categoryFood
                || (hit == null && containsToken(categoryBlob, NON_WINE_TERMS));
        boolean looksWine;
        if (knownNonWine || weightPackaged) {
            looksWine = false;
        } else if (hit != null) {
            looksWine = true;
        } else {
            String blob = blob(rawName, rawCategory, rawFamily);
            if (containsAny(blob, "wine", "cava", "lambrusco")) {
                looksWine = true;
            } else if (containsAny(blob, "beer", "ale", "lager", "ipa", "stout", "cider", "vodka", "rum",
                    "whisky", "whiskey", "gin", "tequila", "brandy")) {
                looksWine = false;
            } else {
                looksWine = containsAny(blob, "sparkling", "champagne", "prosecco", "rose", "rosé");
            }
        }
        return new WineSignals(weightPackaged, knownNonWine, looksWine);
    }

    public static boolean looksLikeWine(String name, String categoryName, String familyName) {
        return wineSignals(name, categoryName, familyName).looksLikeWine();
    }

    public static boolean isKnownNonWine(String name, String categoryName, String familyName) {
        return wineSignals(name, categoryName, familyName).knownNonWine();
    }

    public static boolean isWeightPackaged(String name, String categoryName, String familyName) {
        return WEIGHT_PACKAGE.matcher(nullToEmpty(name) + " " + nullToEmpty(categoryName) + " " + nullToEmpty(familyName)).find();
    }

    public static boolean hasExplicitRoseStyle(String... parts) {
        return containsToken(blob(parts), "rose", "rosado");
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    public static WineProfile infer(String name, String categoryName, String familyName, String description) {
        String blob = blob(name, categoryName, familyName, description);
        Varietal hit = matchNormalizedVarietal(blob);
        String type = hasExplicitRoseStyle(name, categoryName, familyName)
                ? "rose"
                : (hit != null ? hit.wineType : inferTypeNormalized(blob));
        if (hit != null) {
            return new WineProfile(
                    type,
                    hit.label,
                    inferRegionNormalized(blob),
                    inferVintage(name),
                    hit.dryness,
                    hit.body,
                    hit.fruitiness,
                    hit.oak,
                    hit.tannin,
                    hit.aroma,
                    hit.palate,
                    hit.food,
                    hit.finish,
                    true
            );
        }
        return defaultForType(type, inferRegionNormalized(blob), inferVintage(name));
    }

    public static String inferType(String blob) {
        return inferTypeNormalized(normalize(blob));
    }

    private static String inferTypeNormalized(String b) {
        if (containsToken(b, "champagne")) return "champagne";
        if (containsAny(b, "prosecco", "sparkling", "cava", "brut", "cremant", "sekt", "pet nat")) {
            return "sparkling";
        }
        if (containsAny(b, "fortified", "muscat")) return "fortified";
        if (containsToken(b, "port", "sherry")) return "fortified";
        // Token checks for short, ambiguous words: "rosemount" is not a rosé and
        // "porter" is not a port.
        if (containsToken(b, "rose", "rosado")) return "rose";
        if (containsAny(b, "white", "blanc", "chardonnay", "riesling", "grigio", "gris", "moscato", "semillon")) {
            return "white";
        }
        if (containsAny(b, "red", "noir", "shiraz", "syrah", "cabernet", "merlot", "malbec",
                "grenache", "tempranillo", "sangiovese")) {
            return "red";
        }
        // No colour word and no varietal: the bottle colour is genuinely unknown.
        // Defaulting to red invented a "very dry, full body" profile for products
        // such as Brown Brothers Tarango and then ranked them as steak pairings.
        return null;
    }

    /**
     * Type-level fallback. It carries the colour label only: the store has no
     * bottle-specific dryness, body, oak, tannin or pairing data for these rows,
     * so inventing typical values made every generic red look like a steak-ready
     * full-bodied wine. A missing value is scored as unknown, not as a match.
     */
    private static WineProfile defaultForType(String type, String region, String vintage) {
        if (type == null || type.isBlank()) return WineProfile.empty(null);
        String label = switch (type) {
            case "white" -> "White Wine";
            case "rose" -> "Rosé";
            case "sparkling" -> "Sparkling";
            case "champagne" -> "Champagne";
            case "fortified" -> "Fortified";
            default -> "Red Wine";
        };
        return new WineProfile(type, label, region, vintage, null, null, null, null, null,
                List.of(), List.of(), List.of(), null, true);
    }

    private static Varietal matchVarietal(String blob) {
        return matchNormalizedVarietal(normalize(blob));
    }

    private static Varietal matchNormalizedVarietal(String b) {
        if (b.isEmpty()) return null;
        String padded = " " + b + " ";
        Varietal best = null;
        int bestLen = 0;
        for (Varietal v : VARIETALS) {
            if (padded.contains(" " + v.key + " ") && v.key.length() > bestLen) {
                best = v;
                bestLen = v.key.length();
            }
        }
        if (best != null) return best;
        // Fallback for glued tokens such as "SHIRAZ22". Short keys (rose, port) are
        // excluded so that brand words like "Rosemount" or "Porter" never win.
        for (Varietal v : VARIETALS) {
            if (v.key.length() >= 6 && b.contains(v.key) && v.key.length() > bestLen) {
                best = v;
                bestLen = v.key.length();
            }
        }
        return best;
    }

    private static String inferRegion(String blob) {
        return inferRegionNormalized(normalize(blob));
    }

    private static String inferRegionNormalized(String b) {
        if (containsAny(b, "barossa")) return "Barossa";
        if (containsAny(b, "mclaren", "mclaren vale")) return "McLaren Vale";
        if (containsAny(b, "hunter")) return "Hunter Valley";
        if (containsAny(b, "margaret river")) return "Margaret River";
        if (containsAny(b, "yarra")) return "Yarra Valley";
        if (containsAny(b, "adelaide")) return "Adelaide Hills";
        if (containsAny(b, "coonawarra")) return "Coonawarra";
        if (containsAny(b, "marlborough")) return "Marlborough";
        if (containsAny(b, "bordeaux")) return "Bordeaux";
        if (containsAny(b, "burgundy", "bourgogne")) return "Burgundy";
        if (containsAny(b, "chianti", "tuscany")) return "Tuscany";
        if (containsAny(b, "rioja")) return "Rioja";
        if (containsAny(b, "napa")) return "Napa";
        if (containsAny(b, "australia", "australian") || containsToken(b, "sa", "nsw", "vic")) return "Australia";
        return null;
    }

    private static String inferVintage(String name) {
        if (name == null) return null;
        var m = VINTAGE_PATTERN.matcher(name);
        return m.find() ? m.group() : null;
    }

    private static String blob(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p != null && !p.isBlank()) {
                if (!sb.isEmpty()) sb.append(' ');
                sb.append(p);
            }
        }
        return normalize(sb.toString());
    }

    private static final String[][] DIACRITICS = {
            {"à", "a"}, {"á", "a"}, {"â", "a"}, {"ã", "a"}, {"ä", "a"}, {"å", "a"}, {"ā", "a"},
            {"è", "e"}, {"é", "e"}, {"ê", "e"}, {"ë", "e"}, {"ē", "e"}, {"ė", "e"},
            {"ì", "i"}, {"í", "i"}, {"î", "i"}, {"ï", "i"}, {"ī", "i"},
            {"ò", "o"}, {"ó", "o"}, {"ô", "o"}, {"õ", "o"}, {"ö", "o"}, {"ø", "o"}, {"ō", "o"},
            {"ù", "u"}, {"ú", "u"}, {"û", "u"}, {"ü", "u"}, {"ū", "u"},
            {"ñ", "n"}, {"ç", "c"}, {"ß", "ss"}, {"æ", "ae"}, {"œ", "oe"},
            {"ý", "y"}, {"š", "s"}, {"ž", "z"}, {"č", "c"}, {"ř", "r"}
    };

    static String normalize(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(Locale.ROOT);
        if (!isAscii(lower)) {
            for (String[] pair : DIACRITICS) {
                if (lower.indexOf(pair[0]) >= 0) {
                    lower = lower.replace(pair[0], pair[1]);
                }
            }
        }
        String spaced = NON_LETTER.matcher(lower).replaceAll(" ").trim();
        return expandAbbreviations(spaced);
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) return false;
        }
        return true;
    }

    /**
     * Australian POS product names abbreviate heavily ("BLK CLAY SHZ 750ML",
     * "DE BORTOLI S/HIL SSB", "WHT ADML P/GRI"). Without expansion the lexicon sees
     * no varietal at all and falls back to a generic per-type profile.
     *
     * <p>Only whole tokens are rewritten, and only when the token is a known
     * abbreviation, so brand words are left alone. Multi-word pairs are matched
     * before single tokens (for example "p gris" before "gris").
     */
    static String expandAbbreviations(String spaced) {
        if (spaced.isEmpty()) return spaced;
        String expanded = spaced;
        // The multi-word rewrites can only match when one of these tokens is present;
        // skipping the regex passes for ordinary product names is the common case.
        String padded = " " + spaced + " ";
        if (padded.contains(" p ") || padded.contains(" s ") || padded.contains(" cab ") || padded.contains(" shiraz ")) {
            expanded = P_GRIGIO.matcher(expanded).replaceAll("pinot grigio");
            expanded = P_GRIS.matcher(expanded).replaceAll("pinot gris");
            expanded = P_GRI.matcher(expanded).replaceAll("pinot grigio");
            expanded = P_NOIR.matcher(expanded).replaceAll("pinot noir");
            expanded = P_BLANC.matcher(expanded).replaceAll("pinot blanc");
            expanded = S_BLANC.matcher(expanded).replaceAll("sauvignon blanc");
            expanded = CAB_SAUV.matcher(expanded).replaceAll("cabernet sauvignon");
            expanded = CAB_MERL.matcher(expanded).replaceAll("cabernet merlot");
            expanded = S_B.matcher(expanded).replaceAll("sauvignon blanc");
            expanded = SHIRAZ_CAB.matcher(expanded).replaceAll("shiraz cabernet");
        }
        String[] tokens = expanded.split(" ", -1);
        boolean changed = false;
        for (int i = 0; i < tokens.length; i++) {
            String replacement = TOKEN_EXPANSIONS.get(tokens[i]);
            if (replacement != null) {
                tokens[i] = replacement;
                changed = true;
            }
        }
        return changed ? String.join(" ", tokens) : expanded;
    }

    private static final Map<String, String> TOKEN_EXPANSIONS = Map.ofEntries(
            Map.entry("shz", "shiraz"),
            Map.entry("srz", "shiraz"),
            Map.entry("shirz", "shiraz"),
            Map.entry("shraz", "shiraz"),
            Map.entry("syra", "syrah"),
            Map.entry("chd", "chardonnay"),
            Map.entry("chard", "chardonnay"),
            Map.entry("chardy", "chardonnay"),
            Map.entry("cab", "cabernet"),
            Map.entry("sauv", "sauvignon"),
            Map.entry("savv", "sauvignon"),
            Map.entry("sav", "sauvignon"),
            Map.entry("sb", "sauvignon blanc"),
            Map.entry("merl", "merlot"),
            Map.entry("mosc", "moscato"),
            Map.entry("ries", "riesling"),
            Map.entry("malb", "malbec"),
            Map.entry("gren", "grenache"),
            Map.entry("tmpr", "tempranillo"),
            Map.entry("sang", "sangiovese"),
            Map.entry("nebb", "nebbiolo"),
            Map.entry("docetto", "dolcetto"),
            Map.entry("dolc", "dolcetto"),
            Map.entry("tarango", "tarrango"),
            Map.entry("viog", "viognier"),
            Map.entry("sem", "semillon"),
            Map.entry("ssb", "semillon sauvignon"),
            Map.entry("verd", "verdelho"),
            Map.entry("spk", "sparkling"),
            Map.entry("spark", "sparkling"),
            Map.entry("champ", "champagne"),
            Map.entry("pros", "prosecco"),
            Map.entry("gris", "pinot gris"),
            Map.entry("grigio", "pinot grigio")
    );

    private static boolean containsAny(String blob, String... keys) {
        for (String k : keys) {
            if (blob.contains(normalizedTerm(k))) return true;
        }
        return false;
    }

    private static boolean containsToken(String blob, String... keys) {
        String padded = " " + blob + " ";
        for (String key : keys) {
            if (padded.contains(" " + normalizedTerm(key) + " ")) return true;
        }
        return false;
    }

    private static String normalizedTerm(String key) {
        String cached = NORMALIZED_TERMS.get(key);
        if (cached != null) return cached;
        String normalized = normalize(key);
        String existing = NORMALIZED_TERMS.putIfAbsent(key, normalized);
        return existing == null ? normalized : existing;
    }

    /**
     * Style prior for a varietal named in a customer question ("推荐一款 Shiraz").
     * Returns null when the text names no known varietal. Callers must treat the
     * numbers as an inferred style target, never as verified product facts.
     */
    /**
     * Chinese varietal names are common in customer questions but the product
     * names are English. Map the question term onto the same varietal style prior
     * so "推荐一款西拉" ranks Shiraz rather than a generic red.
     */
    private static final Map<String, String> CJK_VARIETAL_ALIASES = Map.ofEntries(
            Map.entry("西拉", "shiraz"),
            Map.entry("设拉子", "shiraz"),
            Map.entry("赤霞珠", "cabernet"),
            Map.entry("梅洛", "merlot"),
            Map.entry("黑皮诺", "pinot noir"),
            Map.entry("霞多丽", "chardonnay"),
            Map.entry("长相思", "sauvignon blanc"),
            Map.entry("雷司令", "riesling"),
            Map.entry("莫斯卡托", "moscato"),
            Map.entry("马尔贝克", "malbec"),
            Map.entry("歌海娜", "grenache"),
            Map.entry("丹魄", "tempranillo"),
            Map.entry("桑娇维塞", "sangiovese"),
            Map.entry("赛美蓉", "semillon"),
            Map.entry("维欧尼", "viognier"),
            Map.entry("佳美", "gamay"),
            Map.entry("仙粉黛", "zinfandel"),
            Map.entry("波特", "port"));

    static String cjkVarietalAlias(String raw) {
        if (raw == null || raw.isBlank()) return null;
        for (Map.Entry<String, String> entry : CJK_VARIETAL_ALIASES.entrySet()) {
            if (raw.contains(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    public static WineProfile varietalProfile(String raw) {
        String alias = cjkVarietalAlias(raw);
        Varietal hit = matchVarietal(alias == null ? raw : alias);
        if (hit == null) return null;
        return new WineProfile(
                hit.wineType,
                hit.label,
                null,
                null,
                hit.dryness,
                hit.body,
                hit.fruitiness,
                hit.oak,
                hit.tannin,
                hit.aroma,
                hit.palate,
                hit.food,
                hit.finish,
                true);
    }

    public static List<String> canonicalFood(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        List<String> out = new ArrayList<>();
        for (String item : raw) {
            String c = canonicalFoodOne(item);
            if (c != null && !out.contains(c)) out.add(c);
        }
        return List.copyOf(out);
    }

    public static String canonicalFoodOne(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String chinese = chineseFood(raw);
        if (chinese != null) return chinese;
        String b = normalize(raw);
        if (b.isEmpty()) return null;
        if (containsAny(b, "steak", "beef")) return "steak";
        if (containsAny(b, "lamb")) return "lamb";
        if (containsAny(b, "chicken")) return "chicken";
        if (containsAny(b, "fish")) return "fish";
        if (containsAny(b, "seafood", "shrimp", "prawn", "oyster", "crab", "mussel")) return "seafood";
        if (containsAny(b, "pasta", "spaghetti", "lasagne", "lasagna")) return "pasta";
        if (containsAny(b, "pizza")) return "pizza";
        if (containsAny(b, "cheese", "charcuterie", "platter", "brie", "cheddar")) return "cheese";
        if (containsAny(b, "dessert", "chocolate", "cake", "pudding", "ice cream")) return "dessert";
        if (containsAny(b, "salad", "vegetarian", "vegan", "veggie", "vegetable")) return "veggie";
        if (containsAny(b, "spicy", "chilli", "chili", "curry", "tandoori", "hot pot")) return "spicy";
        if (containsAny(b, "asian", "chinese", "thai", "indian", "japanese", "sushi", "bbq", "chinese bbq")) {
            if (containsAny(b, "bbq", "barbecue", "barbeque")) return "bbq";
            return "asian";
        }
        if (containsAny(b, "bbq", "barbecue", "grill")) return "bbq";
        if (containsAny(b, "grilled", "meat")) return "grilled_meat";
        return b.replace(' ', '_');
    }

    /**
     * Chinese dish words are stripped by {@link #normalize}, so they need their own
     * mapping. Ordered from most specific to most generic.
     */
    private static String chineseFood(String raw) {
        if (raw.codePoints().noneMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN)) {
            return null;
        }
        if (containsChinese(raw, "牛排", "牛肉", "和牛")) return "steak";
        if (containsChinese(raw, "羊排", "羊肉", "羔羊")) return "lamb";
        if (containsChinese(raw, "鸡肉", "烤鸡", "白切鸡")) return "chicken";
        if (containsChinese(raw, "寿司", "生鱼片", "刺身")) return "seafood";
        if (containsChinese(raw, "海鲜", "虾", "生蚝", "蟹", "贝", "鱼")) return "seafood";
        if (containsChinese(raw, "意面", "意大利面", "通心粉")) return "pasta";
        if (containsChinese(raw, "披萨", "比萨")) return "pizza";
        if (containsChinese(raw, "奶酪", "芝士", "乳酪", "拼盘")) return "cheese";
        if (containsChinese(raw, "甜品", "甜点", "巧克力", "蛋糕")) return "dessert";
        if (containsChinese(raw, "沙拉", "素食", "蔬菜")) return "veggie";
        if (containsChinese(raw, "火锅", "辣", "咖喱", "川菜", "湘菜")) return "spicy";
        if (containsChinese(raw, "中餐", "亚洲菜", "日料", "泰餐", "印度菜")) return "asian";
        if (containsChinese(raw, "烧烤", "烤肉", "碳烤")) return "bbq";
        return null;
    }

    private static boolean containsChinese(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) return true;
        }
        return false;
    }
}
