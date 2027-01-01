/*
 * JIntellitype
 * -----------------
 * Copyright 2005-2019 Emil A. Lefkof III, Melloware Inc.
 *
 * I always give it my best shot to make a program useful and solid, but
 * remember that there is absolutely no warranty for using this program as
 * stated in the following terms:
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.melloware.jintellitype;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Calls Windows directly with the Foreign Function and Memory API, so no DLL is
 * needed. Older Java versions use the JNI version of this class in src/main/java.
 * Keep the package-private methods of both versions the same.
 * <p>
 * Windows delivers hotkeys to the thread that registered them, so one thread
 * owns a hidden window and does all the work that involves it.
 */
final class NativeBridge {

   private static final System.Logger LOGGER = System.getLogger(NativeBridge.class.getName());

   private static final String WINDOW_CLASS = "JIntellitypeHandlerClass";
   private static final String WINDOW_TITLE = "JIntellitypeHandler";

   private static final int ERROR_HOTKEY_ALREADY_REGISTERED = 1409;
   private static final int ERROR_CLASS_ALREADY_EXISTS = 1410;
   private static final int GWLP_WNDPROC = -4;
   private static final int HSHELL_APPCOMMAND = 12;
   private static final int FAPPCOMMAND_MASK = 0xF000;
   private static final int WM_HOTKEY = 0x0312;
   /** Our own message (WM_APP + 1), which tells the window thread to run its tasks. */
   private static final int WM_RUN_TASKS = 0x8001;

   private final JIntellitype owner;
   private final Queue<Task<?>> tasks = new ConcurrentLinkedQueue<>();

   /** The hidden window, or null when not initialized or already terminated. */
   private MemorySegment window;

   /** Only used by the window thread. */
   private int shellHookMessage;

   NativeBridge(JIntellitype owner) {
      this.owner = owner;
   }

   /**
    * There is nothing to load, as user32.dll is part of Windows.
    * <p>
    * @return false, because the JIntellitype DLL is not used
    */
   static boolean load() {
      return false;
   }

   synchronized void initialize() {
      if (!JIntellitype.isJIntellitypeSupported()) {
         // the same error as calling a JNI method without the DLL
         throw new UnsatisfiedLinkError("JIntellitype requires Windows");
      }
      CompletableFuture<MemorySegment> created = new CompletableFuture<>();
      // Not a daemon: the JVM stays alive until terminate()
      Thread.ofPlatform().name("JIntellitype").daemon(false).inheritInheritableThreadLocals(false)
         .start(() -> runWindowThread(created));
      window = await(created);
   }

   synchronized void registerHotKey(int identifier, int modifier, int keycode) {
      MemorySegment hwnd = requireWindow();
      int error = onWindowThread(() -> {
         try (Arena arena = Arena.ofConfined()) {
            MemorySegment state = arena.allocate(Win32.CALL_STATE);
            int registered = (int) Win32.REGISTER_HOT_KEY.invokeExact(state, hwnd, identifier, modifier, keycode);
            return registered != 0 ? 0 : Win32.lastError(state);
         } catch (Throwable ex) {
            throw failure(ex);
         }
      });
      if (error != 0) {
         throw new JIntellitypeException(String.format("Could not register hotkey %d: %s (Windows error %d)", identifier,
            error == ERROR_HOTKEY_ALREADY_REGISTERED ? "the combination is already registered" : "Windows refused it",
            error));
      }
   }

   synchronized void unregisterHotKey(int identifier) {
      MemorySegment hwnd = requireWindow();
      onWindowThread(() -> {
         try {
            // like the DLL, ignore identifiers that aren't registered
            return (int) Win32.UNREGISTER_HOT_KEY.invokeExact(hwnd, identifier);
         } catch (Throwable ex) {
            throw failure(ex);
         }
      });
   }

   synchronized void terminate() {
      if (window == null) {
         return;
      }
      onWindowThread(() -> {
         try {
            Win32.POST_QUIT_MESSAGE.invokeExact(0);
            return null;
         } catch (Throwable ex) {
            throw failure(ex);
         }
      });
      window = null;
   }

   synchronized boolean isRunning(String appName) {
      try (Arena arena = Arena.ofConfined()) {
         // the window class of a java.awt.Frame
         MemorySegment found = (MemorySegment) Win32.FIND_WINDOW.invokeExact(Win32.string(arena, "SunAwtFrame"),
            Win32.string(arena, appName));
         return found.address() != 0;
      } catch (Throwable ex) {
         throw failure(ex);
      }
   }

   private MemorySegment requireWindow() {
      if (window == null) {
         throw new JIntellitypeException("JIntellitype was not initialized properly.");
      }
      return window;
   }

   /** Runs an action on the window thread and waits for its result. */
   private <T> T onWindowThread(Callable<T> action) {
      Task<T> task = new Task<>(action, new CompletableFuture<>());
      tasks.add(task);
      try (Arena arena = Arena.ofConfined()) {
         MemorySegment state = arena.allocate(Win32.CALL_STATE);
         int posted = (int) Win32.POST_MESSAGE.invokeExact(state, window, WM_RUN_TASKS, 0L, 0L);
         if (posted == 0) {
            tasks.remove(task);
            throw Win32.error("Could not reach the JIntellitype thread", state);
         }
      } catch (Throwable ex) {
         throw failure(ex);
      }
      return await(task.result());
   }

   private static <T> T await(CompletableFuture<T> future) {
      try {
         return future.join();
      } catch (CompletionException ex) {
         throw failure(ex.getCause());
      }
   }

   // ---- everything below runs on the window thread ----

   private void runWindowThread(CompletableFuture<MemorySegment> created) {
      // The arena holds the window procedure, so it must outlive the window
      try (Arena arena = Arena.ofConfined()) {
         MemorySegment hwnd = createWindow(arena);
         try {
            listenForMediaKeys(arena, hwnd);
            created.complete(hwnd);
            MemorySegment message = arena.allocate(Win32.MSG);
            while ((int) Win32.GET_MESSAGE.invokeExact(message, MemorySegment.NULL, 0, 0) > 0) {
               int translated = (int) Win32.TRANSLATE_MESSAGE.invokeExact(message);
               long dispatched = (long) Win32.DISPATCH_MESSAGE.invokeExact(message);
            }
         } finally {
            destroyWindow(hwnd);
         }
      } catch (Throwable ex) {
         if (!created.completeExceptionally(ex)) {
            LOGGER.log(System.Logger.Level.ERROR, "The JIntellitype thread failed", ex);
         }
      } finally {
         // Nobody will run these anymore, so don't leave their callers waiting
         for (Task<?> task; (task = tasks.poll()) != null;) {
            task.result().completeExceptionally(new JIntellitypeException("The JIntellitype thread has ended."));
         }
      }
   }

   private MemorySegment createWindow(Arena arena) throws Throwable {
      MemorySegment state = arena.allocate(Win32.CALL_STATE);
      MemorySegment instance = (MemorySegment) Win32.GET_MODULE_HANDLE.invokeExact(MemorySegment.NULL);
      MemorySegment className = Win32.string(arena, WINDOW_CLASS);

      // The class outlives this window and is shared by every class loader that
      // has JIntellitype, so give it a default procedure and set ours per window
      MemorySegment windowClass = arena.allocate(Win32.WNDCLASSEX);
      Win32.set(windowClass, "cbSize", (int) Win32.WNDCLASSEX.byteSize());
      Win32.set(windowClass, "lpfnWndProc", Win32.DEF_WINDOW_PROC_ADDRESS);
      Win32.set(windowClass, "hInstance", instance);
      Win32.set(windowClass, "lpszClassName", className);
      short atom = (short) Win32.REGISTER_CLASS.invokeExact(state, windowClass);
      if (atom == 0 && Win32.lastError(state) != ERROR_CLASS_ALREADY_EXISTS) {
         throw Win32.error("Could not register the hidden window class", state);
      }

      // style 0 creates the window hidden
      MemorySegment hwnd = (MemorySegment) Win32.CREATE_WINDOW.invokeExact(state, 0, className,
         Win32.string(arena, WINDOW_TITLE), 0, 0, 0, 0, 0, MemorySegment.NULL, MemorySegment.NULL, instance,
         MemorySegment.NULL);
      if (hwnd.address() == 0) {
         throw Win32.error("Could not create the hidden window", state);
      }

      MethodHandle procedure = MethodHandles.lookup().bind(this, "windowProcedure",
         MethodType.methodType(long.class, MemorySegment.class, int.class, long.class, long.class));
      MemorySegment stub = Linker.nativeLinker().upcallStub(procedure, Win32.WINDOW_PROCEDURE, arena);
      MemorySegment previous = (MemorySegment) Win32.SET_WINDOW_LONG_PTR.invokeExact(state, hwnd, GWLP_WNDPROC, stub);
      if (previous.address() == 0) {
         throw Win32.error("Could not set the window procedure", state);
      }
      return hwnd;
   }

   private void listenForMediaKeys(Arena arena, MemorySegment hwnd) throws Throwable {
      // Media keys arrive as shell hook messages
      shellHookMessage = (int) Win32.REGISTER_WINDOW_MESSAGE.invokeExact(Win32.string(arena, "SHELLHOOK"));
      if ((int) Win32.REGISTER_SHELL_HOOK_WINDOW.invokeExact(hwnd) == 0) {
         LOGGER.log(System.Logger.Level.WARNING,
            "Could not register window as a shell hook window. Media keys will not be detected.");
      }
   }

   private static void destroyWindow(MemorySegment hwnd) throws Throwable {
      int deregistered = (int) Win32.DEREGISTER_SHELL_HOOK_WINDOW.invokeExact(hwnd);
      int destroyed = (int) Win32.DESTROY_WINDOW.invokeExact(hwnd);
   }

   /** Called by Windows. An exception that escapes from here would crash the JVM. */
   private long windowProcedure(MemorySegment hwnd, int message, long wParam, long lParam) {
      try {
         if (message == WM_RUN_TASKS) {
            for (Task<?> task; (task = tasks.poll()) != null;) {
               task.run();
            }
            return 0;
         }
         if (message == WM_HOTKEY) {
            owner.onHotKey((int) wParam);
            return 1;
         }
         if (message == shellHookMessage && shellHookMessage != 0) {
            if (wParam == HSHELL_APPCOMMAND) {
               // GET_APPCOMMAND_LPARAM: the high word without the device bits
               owner.onIntellitype((int) (lParam >>> 16) & 0xFFFF & ~FAPPCOMMAND_MASK);
            }
            return 1;
         }
         return (long) Win32.DEF_WINDOW_PROC.invokeExact(hwnd, message, wParam, lParam);
      } catch (Throwable ex) {
         LOGGER.log(System.Logger.Level.ERROR, "Could not handle window message " + message, ex);
         return 0;
      }
   }

   private record Task<T>(Callable<T> action, CompletableFuture<T> result) {
      void run() {
         try {
            result.complete(action.call());
         } catch (Throwable ex) {
            result.completeExceptionally(ex);
         }
      }
   }

   /** Errors, such as denied native access, surface as JIntellitypeException like in the JNI version. */
   private static RuntimeException failure(Throwable ex) {
      if (ex instanceof JIntellitypeException known) {
         return known;
      }
      Throwable cause = ex instanceof ExceptionInInitializerError && ex.getCause() != null ? ex.getCause() : ex;
      return new JIntellitypeException("Could not call the Windows API: " + cause.getMessage(), cause);
   }

   /** The Windows functions. Only initialized on Windows. */
   private static final class Win32 {

      private static final Linker LINKER = Linker.nativeLinker();
      private static final SymbolLookup USER32 = SymbolLookup.libraryLookup("user32.dll", Arena.global());
      private static final SymbolLookup KERNEL32 = SymbolLookup.libraryLookup("kernel32.dll", Arena.global());

      /** Windows may overwrite GetLastError before we can ask for it, so capture it with the call. */
      static final StructLayout CALL_STATE = Linker.Option.captureStateLayout();
      private static final Linker.Option CAPTURE_ERROR = Linker.Option.captureCallState("GetLastError");
      private static final VarHandle LAST_ERROR = CALL_STATE
         .varHandle(MemoryLayout.PathElement.groupElement("GetLastError"));

      static final StructLayout WNDCLASSEX = MemoryLayout.structLayout(
         JAVA_INT.withName("cbSize"),
         JAVA_INT.withName("style"),
         ADDRESS.withName("lpfnWndProc"),
         JAVA_INT.withName("cbClsExtra"),
         JAVA_INT.withName("cbWndExtra"),
         ADDRESS.withName("hInstance"),
         ADDRESS.withName("hIcon"),
         ADDRESS.withName("hCursor"),
         ADDRESS.withName("hbrBackground"),
         ADDRESS.withName("lpszMenuName"),
         ADDRESS.withName("lpszClassName"),
         ADDRESS.withName("hIconSm"));

      static final StructLayout MSG = MemoryLayout.structLayout(
         ADDRESS.withName("hwnd"),
         JAVA_INT.withName("message"),
         MemoryLayout.paddingLayout(4),
         JAVA_LONG.withName("wParam"),
         JAVA_LONG.withName("lParam"),
         JAVA_INT.withName("time"),
         JAVA_INT.withName("x"),
         JAVA_INT.withName("y"),
         JAVA_INT.withName("lPrivate"));

      static final FunctionDescriptor WINDOW_PROCEDURE = FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG,
         JAVA_LONG);

      static final MemorySegment DEF_WINDOW_PROC_ADDRESS = USER32.findOrThrow("DefWindowProcW");
      static final MethodHandle DEF_WINDOW_PROC = user32("DefWindowProcW", WINDOW_PROCEDURE);

      static final MethodHandle GET_MODULE_HANDLE = LINKER.downcallHandle(KERNEL32.findOrThrow("GetModuleHandleW"),
         FunctionDescriptor.of(ADDRESS, ADDRESS));
      static final MethodHandle REGISTER_CLASS = user32("RegisterClassExW",
         FunctionDescriptor.of(JAVA_SHORT, ADDRESS), CAPTURE_ERROR);
      static final MethodHandle CREATE_WINDOW = user32("CreateWindowExW",
         FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
            ADDRESS, ADDRESS, ADDRESS, ADDRESS),
         CAPTURE_ERROR);
      static final MethodHandle SET_WINDOW_LONG_PTR = user32("SetWindowLongPtrW",
         FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, ADDRESS), CAPTURE_ERROR);
      static final MethodHandle DESTROY_WINDOW = user32("DestroyWindow", FunctionDescriptor.of(JAVA_INT, ADDRESS));
      static final MethodHandle FIND_WINDOW = user32("FindWindowW", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));

      static final MethodHandle GET_MESSAGE = user32("GetMessageW",
         FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT));
      static final MethodHandle TRANSLATE_MESSAGE = user32("TranslateMessage",
         FunctionDescriptor.of(JAVA_INT, ADDRESS));
      static final MethodHandle DISPATCH_MESSAGE = user32("DispatchMessageW",
         FunctionDescriptor.of(JAVA_LONG, ADDRESS));
      static final MethodHandle POST_MESSAGE = user32("PostMessageW",
         FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG), CAPTURE_ERROR);
      static final MethodHandle POST_QUIT_MESSAGE = user32("PostQuitMessage", FunctionDescriptor.ofVoid(JAVA_INT));
      static final MethodHandle REGISTER_WINDOW_MESSAGE = user32("RegisterWindowMessageW",
         FunctionDescriptor.of(JAVA_INT, ADDRESS));

      static final MethodHandle REGISTER_HOT_KEY = user32("RegisterHotKey",
         FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT), CAPTURE_ERROR);
      static final MethodHandle UNREGISTER_HOT_KEY = user32("UnregisterHotKey",
         FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
      static final MethodHandle REGISTER_SHELL_HOOK_WINDOW = user32("RegisterShellHookWindow",
         FunctionDescriptor.of(JAVA_INT, ADDRESS));
      static final MethodHandle DEREGISTER_SHELL_HOOK_WINDOW = user32("DeregisterShellHookWindow",
         FunctionDescriptor.of(JAVA_INT, ADDRESS));

      private static MethodHandle user32(String name, FunctionDescriptor descriptor, Linker.Option... options) {
         return LINKER.downcallHandle(USER32.findOrThrow(name), descriptor, options);
      }

      static MemorySegment string(Arena arena, String value) {
         return arena.allocateFrom(value, StandardCharsets.UTF_16LE);
      }

      static void set(MemorySegment struct, String field, int value) {
         struct.set(JAVA_INT, WNDCLASSEX.byteOffset(MemoryLayout.PathElement.groupElement(field)), value);
      }

      static void set(MemorySegment struct, String field, MemorySegment value) {
         struct.set(ADDRESS, WNDCLASSEX.byteOffset(MemoryLayout.PathElement.groupElement(field)), value);
      }

      static int lastError(MemorySegment state) {
         return (int) LAST_ERROR.get(state, 0L);
      }

      static JIntellitypeException error(String message, MemorySegment state) {
         return new JIntellitypeException(message + " (Windows error " + lastError(state) + ")");
      }
   }
}
