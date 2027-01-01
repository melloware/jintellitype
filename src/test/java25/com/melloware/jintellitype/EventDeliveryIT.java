package com.melloware.jintellitype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

import org.junit.Before;
import org.junit.Test;

/**
 * Posts the messages Windows would send to the hidden window and checks that
 * they reach the listeners. Runs against both the JNI and the FFM bridge.
 */
public class EventDeliveryIT {

    private static final int WM_HOTKEY = 0x0312;
    private static final int HSHELL_APPCOMMAND = 12;
    private static final int FAPPCOMMAND_OEM = 0x1000;

    @Before
    public void windowsOnly() {
        assumeTrue(JIntellitype.isJIntellitypeSupported());
    }

    @Test
    public void hotkeyReachesListenerOnEventDispatchThread() throws Throwable {
        JIntellitype jintellitype = JIntellitype.getInstance();
        BlockingQueue<Integer> received = new LinkedBlockingQueue<>();
        BlockingQueue<Boolean> onEdt = new LinkedBlockingQueue<>();
        HotkeyListener listener = id -> {
            onEdt.add(SwingUtilities.isEventDispatchThread());
            received.add(id);
        };
        jintellitype.addHotKeyListener(listener);
        try {
            post(WM_HOTKEY, 4711, 0);
            assertEquals(Integer.valueOf(4711), received.poll(5, TimeUnit.SECONDS));
            assertTrue(onEdt.take());
        } finally {
            jintellitype.removeHotKeyListener(listener);
        }
    }

    @Test
    public void mediaKeyReachesListenerWithoutDeviceBits() throws Throwable {
        JIntellitype jintellitype = JIntellitype.getInstance();
        BlockingQueue<Integer> received = new LinkedBlockingQueue<>();
        IntellitypeListener listener = received::add;
        jintellitype.addIntellitypeListener(listener);
        try {
            long command = JIntellitypeConstants.APPCOMMAND_MEDIA_PLAY_PAUSE;
            post(shellHookMessage(), HSHELL_APPCOMMAND, (command | FAPPCOMMAND_OEM) << 16);
            assertEquals(Integer.valueOf((int) command), received.poll(5, TimeUnit.SECONDS));
        } finally {
            jintellitype.removeIntellitypeListener(listener);
        }
    }

    @Test
    public void findsRunningInstanceByFrameTitle() {
        assumeTrue(!GraphicsEnvironment.isHeadless());
        String title = "JIntellitype test " + System.nanoTime();
        assertFalse(JIntellitype.checkInstanceAlreadyRunning(title));
        Frame frame = new Frame(title);
        try {
            frame.addNotify(); // creates the native window without showing it
            assertTrue(JIntellitype.checkInstanceAlreadyRunning(title));
        } finally {
            frame.dispose();
        }
    }

    private static int shellHookMessage() throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            return (int) user32("RegisterWindowMessageW",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
                .invokeExact(arena.allocateFrom("SHELLHOOK", StandardCharsets.UTF_16LE));
        }
    }

    private static void post(int message, long wParam, long lParam) throws Throwable {
        int posted = (int) user32("PostMessageW",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG))
            .invokeExact(hiddenWindow(), message, wParam, lParam);
        assertNotEquals(0, posted);
    }

    /** Finds our own hidden window, as other applications may use JIntellitype too. */
    private static MemorySegment hiddenWindow() throws Throwable {
        MethodHandle findWindowEx = user32("FindWindowExW",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        MethodHandle windowProcess = user32("GetWindowThreadProcessId",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment className = arena.allocateFrom("JIntellitypeHandlerClass", StandardCharsets.UTF_16LE);
            MemorySegment pid = arena.allocate(ValueLayout.JAVA_INT);
            // The JNI bridge creates its window asynchronously
            for (int attempt = 0; attempt < 100; attempt++) {
                MemorySegment window = MemorySegment.NULL;
                while (true) {
                    window = (MemorySegment) findWindowEx.invokeExact(MemorySegment.NULL, window, className,
                        MemorySegment.NULL);
                    if (window.address() == 0) {
                        break;
                    }
                    int thread = (int) windowProcess.invokeExact(window, pid);
                    if (thread != 0 && pid.get(ValueLayout.JAVA_INT, 0) == ProcessHandle.current().pid()) {
                        return window;
                    }
                }
                Thread.sleep(50);
            }
        }
        throw new AssertionError("hidden window not found");
    }

    private static MethodHandle user32(String name, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(
            SymbolLookup.libraryLookup("user32.dll", Arena.global()).findOrThrow(name), descriptor);
    }
}
