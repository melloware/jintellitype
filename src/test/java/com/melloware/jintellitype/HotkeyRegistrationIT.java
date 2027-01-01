package com.melloware.jintellitype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.awt.event.InputEvent;

import org.junit.Test;

public class HotkeyRegistrationIT {

    private static final int FIRST = 501;
    private static final int SECOND = 502;
    private static final String COMBINATION = "CTRL+ALT+SHIFT+F23";

    @Test
    public void registeringTakenCombinationThrows() {
        assumeTrue(JIntellitype.isJIntellitypeSupported());
        JIntellitype jintellitype = JIntellitype.getInstance();

        jintellitype.registerHotKey(FIRST, COMBINATION);
        try {
            JIntellitypeException ex = assertThrows(JIntellitypeException.class,
                () -> jintellitype.registerHotKey(SECOND, COMBINATION));
            // 1409 = ERROR_HOTKEY_ALREADY_REGISTERED
            assertTrue(ex.getMessage(), ex.getMessage().startsWith("Could not register hotkey 502"));
            assertTrue(ex.getMessage(), ex.getMessage().contains("1409"));
        } finally {
            jintellitype.unregisterHotKey(FIRST);
        }
    }

    @Test
    public void combinationCanBeRegisteredAgainAfterUnregistering() {
        assumeTrue(JIntellitype.isJIntellitypeSupported());
        JIntellitype jintellitype = JIntellitype.getInstance();

        jintellitype.registerHotKey(FIRST, COMBINATION);
        jintellitype.unregisterHotKey(FIRST);
        jintellitype.registerHotKey(SECOND, COMBINATION);
        jintellitype.unregisterHotKey(SECOND);
    }

    @Test
    @SuppressWarnings("deprecation")
    public void swingHotKeyAcceptsLegacyModifiers() {
        assertSwingModifiers(JIntellitype.MOD_SHIFT, InputEvent.SHIFT_MASK);
        assertSwingModifiers(JIntellitype.MOD_CONTROL, InputEvent.CTRL_MASK);
        assertSwingModifiers(JIntellitype.MOD_WIN, InputEvent.META_MASK);
        assertSwingModifiers(JIntellitype.MOD_ALT, InputEvent.ALT_MASK);
        assertSwingModifiers(JIntellitype.MOD_CONTROL + JIntellitype.MOD_SHIFT,
            InputEvent.CTRL_MASK | InputEvent.SHIFT_MASK);
    }

    @Test
    public void swingHotKeyAcceptsExtendedModifiers() {
        assertSwingModifiers(0, 0);
        assertSwingModifiers(JIntellitype.MOD_SHIFT, InputEvent.SHIFT_DOWN_MASK);
        assertSwingModifiers(JIntellitype.MOD_CONTROL, InputEvent.CTRL_DOWN_MASK);
        assertSwingModifiers(JIntellitype.MOD_WIN, InputEvent.META_DOWN_MASK);
        assertSwingModifiers(JIntellitype.MOD_ALT, InputEvent.ALT_DOWN_MASK);
    }

    private static void assertSwingModifiers(int expected, int swingModifiers) {
        assertEquals(expected, JIntellitype.swingHotKeyModifiers(swingModifiers));
    }
}
