package cn.jumpmobile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class ActivationManagerTest {
    @Test
    public void normalizesCodes() {
        assertEquals("JUMP-23456-ABCDE-FGHJK-MNPQR",
                ActivationManager.normalizeCode("jump 23456 abcde fghjk mnpqr"));
        assertEquals("", ActivationManager.normalizeCode("invalid"));
    }

    @Test
    public void createsStableSha256() {
        String first = ActivationManager.sha256Hex("test");
        assertEquals(64, first.length());
        assertEquals(first, ActivationManager.sha256Hex("test"));
        assertTrue(first.matches("[a-f0-9]{64}"));
    }
}
