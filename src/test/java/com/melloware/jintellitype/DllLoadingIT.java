package com.melloware.jintellitype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

public class DllLoadingIT {

    private static final int ALT_SHIFT_B = 89;
    
    @Test
    public void testDllLoading() {
        // skip test on non-windows platforms
        assumeTrue(JIntellitype.isJIntellitypeSupported());
        
        assertEquals(!usesFfm(), JIntellitype.isDllLoaded);
        
        JIntellitype.getInstance().registerHotKey(ALT_SHIFT_B, JIntellitype.MOD_ALT + JIntellitype.MOD_SHIFT, 'B');
        JIntellitype.getInstance().unregisterHotKey(ALT_SHIFT_B);
    }

    /** Java 25 and higher pick the DLL-free classes, unless multi-release JARs are turned off. */
    private static boolean usesFfm() {
        return Double.parseDouble(System.getProperty("java.specification.version")) >= 25
            && !"false".equals(System.getProperty("jdk.util.jar.enableMultiRelease"));
    }
}
