package dev.anya.lootrecipe;

import com.google.gson.*;
import java.util.*;

/** Analytic selection shares only; never simulates or invents final container odds. */
public final class Odds {
    private Odds() {}
    public static List<String> describe(JsonObject table, int poolIndex, int entryIndex, boolean modifiersPresent) {
        List<String> lines = new ArrayList<>();
        JsonArray pools = Catalog.array(table,"pools");
        if (poolIndex < 0 || poolIndex >= pools.size()) return List.of("Odds unknown: missing pool");
        JsonObject pool = pools.get(poolIndex).getAsJsonObject(); JsonArray entries = Catalog.array(pool,"entries");
        JsonObject entry = entries.get(entryIndex).getAsJsonObject();
        int weight = JsonViews.integer(entry,"weight",1); int quality = JsonViews.integer(entry,"quality",0);
        lines.add("Relative weight: " + weight + "; quality: " + quality + ". A weight is not a percentage.");
        boolean flat = true, conditional = !Catalog.array(pool,"conditions").isEmpty() || !Catalog.array(table,"conditions").isEmpty()
                || !Catalog.array(table,"neoforge:conditions").isEmpty() || !Catalog.array(pool,"neoforge:conditions").isEmpty();
        boolean functions = !Catalog.array(table,"functions").isEmpty() || !Catalog.array(pool,"functions").isEmpty();
        long total = 0;
        for (JsonElement e : entries) {
            if (!e.isJsonObject()) { flat = false; continue; }
            JsonObject o = e.getAsJsonObject(); String type = JsonViews.str(o,"type","");
            if (!Set.of("minecraft:item","minecraft:empty").contains(type)) flat = false;
            if (!Catalog.array(o,"conditions").isEmpty() || !Catalog.array(o,"neoforge:conditions").isEmpty() || JsonViews.integer(o,"quality",0) != 0) conditional = true;
            if (!Catalog.array(o,"functions").isEmpty()) functions = true;
            total += Math.max(0,JsonViews.integer(o,"weight",1));
        }
        if (!flat || total == 0 || total > Integer.MAX_VALUE) {
            lines.add("Per-roll and at-least-one-per-container odds: unknown (tag expansion, nested/compound entry, or no positive weights). No estimate made."); return lines;
        }
        double probability = (double)Math.max(0,weight)/total;
        String pct = String.format(Locale.ROOT,"%.5f%%", probability*100);
        if (conditional) lines.add("Conditional weight share: " + pct + " per roll ONLY if every listed entry is eligible and luck=0; method weight/sum(weights). Actual context odds unknown.");
        else lines.add("Exact under the vanilla selection model: " + pct + " per pool roll = " + weight + "/" + total + " (before functions/modifiers; assumes no code changes the selector). This describes this entry, not all sources of its item.");
        Integer rolls = fixedNonnegativeInteger(pool.get("rolls"));
        Integer bonus = pool.has("bonus_rolls") ? fixedNonnegativeInteger(pool.get("bonus_rolls")) : 0;
        if (!conditional && !functions && !modifiersPresent && rolls != null && bonus != null && bonus == 0) {
            double atLeast = 1-Math.pow(1-probability,rolls);
            lines.add(String.format(Locale.ROOT,"Exact at-least-one selection of THIS entry in this pool: %.5f%%; method 1-(1-p)^n, n=%d independent fixed rolls.",atLeast*100,rolls));
            lines.add("This is an entry-selection calculation under vanilla semantics. Final whole-container/item delivery remains unknown or unaggregated across other pools, callers and opaque hooks.");
        } else lines.add("At-least-one-per-container odds: unknown; conditions, functions, variable/bonus rolls or discoverable modifiers prevent a supported exact calculation.");
        if (modifiersPresent) lines.add("Global modifier resources are present. Their active order and effects are not assumed; final item delivery can differ from entry selection.");
        return lines;
    }
    private static Integer fixedNonnegativeInteger(JsonElement e) {
        try {
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return null;
            int n = e.getAsBigDecimal().intValueExact(); return n >= 0 && n <= 1000000 ? n : null;
        } catch (RuntimeException ex) { return null; }
    }
}
