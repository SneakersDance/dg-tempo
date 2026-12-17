package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;
import org.junit.Test;

public class UpdateCheckTest {
    @Test public void comparesNumbersNotText() {
        assertTrue(UpdateCheck.newer("1.0.10", "1.0.9"));
        assertTrue(UpdateCheck.newer("1.1", "1.0.99"));
        assertTrue(UpdateCheck.newer("2.0.0", "1.9.9"));
        assertTrue(UpdateCheck.newer("1.0.1", "1.0.0-dev"));
        assertFalse(UpdateCheck.newer("1.0.9", "1.0.9"));
        assertFalse(UpdateCheck.newer("1.0.9", "1.0.10"));       // newer than the site: a build still being published
        assertFalse(UpdateCheck.newer("1.0", "1.0.0"));
    }

    @Test public void onlyAVersionNumberCounts() {
        assertEquals("1.0.42", UpdateCheck.parse("1.0.42\n"));
        for (String s : new String[]{"", "no version", "<html><body>Log in</body></html>", "42", "1.0.42 <b>", "1.0.99999999999"}) assertNull(s, UpdateCheck.parse(s));
    }
}
