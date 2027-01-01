package com.melloware.jintellitype;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Key names must resolve to Windows virtual-key codes, because that is what
 * RegisterHotKey expects. Expected values are the VK_* codes from WinUser.h.
 */
public class KeycodeMappingIT {

    @Test
    public void namedPunctuationUsesMainKeyboardKeys() {
        assertKeycode("minus", 0xBD); // VK_OEM_MINUS
        assertKeycode("period", 0xBE); // VK_OEM_PERIOD
        assertKeycode("plus", 0xBB); // VK_OEM_PLUS
    }

    @Test
    public void literalPunctuationIsSupported() {
        assertKeycode("-", 0xBD); // VK_OEM_MINUS
        assertKeycode(",", 0xBC); // VK_OEM_COMMA
        assertKeycode(".", 0xBE); // VK_OEM_PERIOD
        assertKeycode("=", 0xBB); // VK_OEM_PLUS
        assertKeycode(";", 0xBA); // VK_OEM_1
        assertKeycode("/", 0xBF); // VK_OEM_2
        assertKeycode("`", 0xC0); // VK_OEM_3
        assertKeycode("[", 0xDB); // VK_OEM_4
        assertKeycode("\\", 0xDC); // VK_OEM_5
        assertKeycode("]", 0xDD); // VK_OEM_6
        assertKeycode("'", 0xDE); // VK_OEM_7
    }

    @Test
    public void numpadAndLetterKeysAreUnchanged() {
        assertKeycode("subtract", 0x6D); // VK_SUBTRACT
        assertKeycode("decimal", 0x6E); // VK_DECIMAL
        assertKeycode("add", 0x6B); // VK_ADD
        assertKeycode("A", 0x41);
    }

    @Test
    public void functionKeysUseWindowsCodes() {
        for (int i = 1; i <= 24; i++) {
            assertKeycode("F" + i, 0x70 + i - 1); // VK_F1 to VK_F24
        }
    }

    private static void assertKeycode(String key, int expected) {
        assertEquals("keycode for '" + key + "'", Integer.valueOf(expected), JIntellitype.keycodeOf(key));
    }
}
