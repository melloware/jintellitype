package com.melloware.jintellitype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

/**
 * The thread behind JIntellitype keeps the JVM alive until cleanUp() is called.
 * Needs its own JVM, because the singleton can't be used after cleaning up.
 */
public class CleanUpIT {

    @Test
    public void jvmStaysAliveUntilCleanUp() throws Exception {
        assumeTrue(JIntellitype.isJIntellitypeSupported());
        Process process = start("keep");
        try {
            assertFalse("JVM exited without cleanUp()", process.waitFor(4, TimeUnit.SECONDS));
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    public void jvmExitsAfterCleanUp() throws Exception {
        assumeTrue(JIntellitype.isJIntellitypeSupported());
        Process process = start("cleanUp");
        try {
            assertTrue("JVM still running after cleanUp()", process.waitFor(20, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
        } finally {
            process.destroyForcibly();
        }
    }

    private static Process start(String mode) throws Exception {
        List<String> command = new ArrayList<>(Arrays.asList(
            System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
            "-cp", classpath()));
        String multiRelease = System.getProperty("jdk.util.jar.enableMultiRelease");
        if (multiRelease != null) {
            command.add(1, "-Djdk.util.jar.enableMultiRelease=" + multiRelease);
        }
        command.addAll(Arrays.asList(App.class.getName(), mode));
        return new ProcessBuilder(command).inheritIO().start();
    }

    private static String classpath() throws Exception {
        return new File(JIntellitype.class.getProtectionDomain().getCodeSource().getLocation().toURI())
            + File.pathSeparator
            + new File(CleanUpIT.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    public static class App {
        public static void main(String[] args) {
            JIntellitype jintellitype = JIntellitype.getInstance();
            jintellitype.registerHotKey(1, JIntellitype.MOD_ALT + JIntellitype.MOD_SHIFT, 0x85); // VK_F22
            if ("cleanUp".equals(args[0])) {
                jintellitype.cleanUp();
            }
        }
    }
}
