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
}
