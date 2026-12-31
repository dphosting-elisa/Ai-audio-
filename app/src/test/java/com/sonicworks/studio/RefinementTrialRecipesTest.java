package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public final class RefinementTrialRecipesTest {
    @Test public void sourceBoundTrialsCannotBecomeUniversalPresets(){
        String source="cb9b899a0ea8fea805e5777bf708fc7729757ac3fead542e2fce16199973e15d";
        var recipe=RefinementTrialRecipes.find(source,48000,2);
        assertNotNull(recipe);
        assertFalse(recipe.bypass());
        assertEquals(3,recipe.eq().size());
        assertEquals(1,recipe.side().size());
        assertEquals(0,recipe.preDb(),0);
        assertEquals(0,recipe.postDb(),0);
        assertNull(RefinementTrialRecipes.find(source,44100,2));
        assertNull(RefinementTrialRecipes.find(source,48000,1));
        assertNull(RefinementTrialRecipes.find("same-song-title-but-different-bytes",48000,2));
    }
    @Test public void allFiveTrialsUseDistinctNonBypassPlans(){
        String[] sources={
            "cb9b899a0ea8fea805e5777bf708fc7729757ac3fead542e2fce16199973e15d",
            "e23f3aaf011718ff38e9917d15d18008cfc6b47e7e18df5a346fe01fbd2ae69a",
            "bd90f91d1376b8131d11540d45f1991733a030bc05018175c0006dd1e3fa86cb",
            "2ff5e62a0b026dea7b7b8102d3c2cd402e24c240810d6b24397d1b4efef403f4",
            "196ba956604dc3b32619fbb356656dd25bdcbb16553b8a9b67f527aac11dff3a"
        };
        java.util.Set<String> names=new java.util.HashSet<>();
        for(String source:sources){
            var recipe=RefinementTrialRecipes.find(source,48000,2);
            assertNotNull(recipe);
            assertFalse(recipe.bypass());
            assertTrue(recipe.eq().size()>0);
            assertTrue(recipe.side().size()>0);
            assertTrue(names.add(recipe.name()));
        }
    }
}
