package dev.anya.lootrecipe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Prepared for the hosted JUnit task only; these files are not execution evidence. */
final class OddsTest {
    private JsonObject table(){return JsonParser.parseString("""
        {"type":"minecraft:chest","pools":[{"rolls":2,"entries":[
          {"type":"minecraft:item","name":"minecraft:diamond","weight":1},
          {"type":"minecraft:item","name":"minecraft:iron_ingot","weight":3}
        ]}]}
        """).getAsJsonObject();}
    private String description(JsonObject t,boolean modifiers){return String.join("\n",Odds.describe(t,0,0,modifiers));}
    @Test void fixedPoolReportsPerRollAndAtLeastOneSelectionWithAssumptions(){
        String s=description(table(),false);
        assertTrue(s.contains("25.00000%"));assertTrue(s.contains("43.75000%"));
        assertTrue(s.contains("vanilla selection model"));assertTrue(s.contains("Final whole-container/item delivery remains unknown"));
    }
    @Test void poolLoadConditionCannotBeCalledUnconditional(){
        JsonObject t=table();t.getAsJsonArray("pools").get(0).getAsJsonObject().add("neoforge:conditions",JsonParser.parseString("[{\"type\":\"neoforge:false\"}]"));
        String s=description(t,false);assertTrue(s.contains("Conditional weight share"));assertFalse(s.contains("Exact under"));assertFalse(s.contains("43.75000%"));
    }
    @Test void qualityAndRuntimeConditionsMakeTheShareConditional(){
        JsonObject t=table();t.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(1).getAsJsonObject().addProperty("quality",2);
        String s=description(t,false);assertTrue(s.contains("luck=0"));assertTrue(s.contains("Actual context odds unknown"));
    }
    @Test void tagExpansionDeclinesUnsupportedProbability(){
        JsonObject t=table();t.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(1).getAsJsonObject().addProperty("type","minecraft:tag");
        String s=description(t,false);assertTrue(s.contains("No estimate made"));assertFalse(s.contains("25.00000%"));
    }
    @Test void discoverableModifiersPreventContainerCalculation(){
        String s=description(table(),true);assertTrue(s.contains("25.00000%"));assertFalse(s.contains("43.75000%"));assertTrue(s.contains("Their active order and effects are not assumed"));
    }
    @Test void vanillaIntegerOverflowCannotBeReportedExact(){
        JsonObject t=table();t.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").forEach(e->e.getAsJsonObject().addProperty("weight",Integer.MAX_VALUE));
        String s=description(t,false);assertTrue(s.contains("No estimate made"));assertFalse(s.contains("Exact under"));
    }
}
