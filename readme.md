<div align="center">

<a href="https://github.com/melloware/jintellitype"><img src="src/test/resources/jintellitype.png" alt="JIntellitype logo" /></a>

# JIntellitype

**Global hotkeys and media keys for Java applications on Windows**

[![Maven Central](https://img.shields.io/maven-central/v/com.melloware/jintellitype.svg?style=for-the-badge)](https://central.sonatype.com/artifact/com.melloware/jintellitype)
[![Javadoc](https://javadoc.io/badge/com.melloware/jintellitype.svg?style=for-the-badge)](https://javadoc.io/doc/com.melloware/jintellitype)
[![License](https://img.shields.io/badge/license-Apache%202.0-yellow.svg?style=for-the-badge)](license.txt)

</div>

JIntellitype lets a Java application respond to the keyboard even when it doesn't have focus. It is a small bridge to the Windows API that does two things:

- **Global hotkeys**: register system-wide combinations such as `Ctrl+Alt+J` and get a callback when they are pressed.
- **Media and application keys**: get notified of Play/Pause, Next Track, Volume, Browser Back and the other special keys found on many keyboards (Microsoft calls these *Intellitype* commands).

It has no runtime dependencies. On Java 25 and later it calls Windows directly through the [Foreign Function & Memory API](https://openjdk.org/jeps/454), without a DLL. Earlier versions use JNI, with the native DLLs shipped inside the JAR.

## Table of Contents

- [Requirements](#requirements)
- [Installation](#installation)
- [Quick Start](#quick-start)
- [Usage](#usage)
  - [Registering hotkeys](#registering-hotkeys)
  - [Handling media keys](#handling-media-keys)
  - [Detecting a running instance](#detecting-a-running-instance)
  - [Cleaning up](#cleaning-up)
- [Troubleshooting](#troubleshooting)
- [Building from Source](#building-from-source)
- [Releasing](#releasing)
- [Contributing](#contributing)
- [Support](#support)
- [License](#license)

## Requirements

- Windows, with a 32-bit (x86) or 64-bit (x64) JVM
- Java 8 or higher, including the `java.desktop` module (AWT/Swing)

## Installation

**Maven**

```xml
<dependency>
    <groupId>com.melloware</groupId>
    <artifactId>jintellitype</artifactId>
    <version>2.0.0</version>
</dependency>
```

**Gradle**

```groovy
implementation 'com.melloware:jintellitype:2.0.0'
```

See [Maven Central](https://central.sonatype.com/artifact/com.melloware/jintellitype) for the latest version.

There is nothing else to install, and the same JAR works on every Java version. On Java 25 and later, no DLL is extracted or loaded. On earlier versions, the DLL matching your JVM is extracted on first use to `%USERPROFILE%\AppData\Local\jintellitype\<version>` and loaded from there. If `AppData\Local` doesn't exist, the Java temp directory is used instead.

## Quick Start

```java
import com.melloware.jintellitype.JIntellitype;

public class QuickStart {

    private static final int HELLO_HOTKEY = 1;

    public static void main(String[] args) {
        if (!JIntellitype.isJIntellitypeSupported()) {
            System.err.println("JIntellitype requires Windows");
            return;
        }

        JIntellitype jintellitype = JIntellitype.getInstance();

        // Release native resources when the application exits
        Runtime.getRuntime().addShutdownHook(new Thread(jintellitype::cleanUp));

        jintellitype.addHotKeyListener(identifier -> {
            if (identifier == HELLO_HOTKEY) {
                System.out.println("Ctrl+Alt+J pressed");
            }
        });
        jintellitype.addIntellitypeListener(command ->
                System.out.println("Media key pressed: " + command));

        jintellitype.registerHotKey(HELLO_HOTKEY, "CTRL+ALT+J");
        System.out.println("Press Ctrl+Alt+J in any window, or Ctrl+C here to quit");
    }
}
```

For a complete Swing application, see [`JIntellitypeDemo`](src/main/java/com/melloware/jintellitype/JIntellitypeDemo.java).

## Usage

### Registering hotkeys

Give each hotkey an identifier that is unique within your application. Every `HotkeyListener` receives the identifier of the hotkey that was pressed. There are three ways to register one:

```java
// 1. As a string (case-insensitive, no spaces)
jintellitype.registerHotKey(1, "CTRL+SHIFT+F11");

// 2. With JIntellitype modifiers and a Windows virtual-key code
jintellitype.registerHotKey(2, JIntellitype.MOD_ALT + JIntellitype.MOD_SHIFT, 'B');

// 3. With Swing modifiers (java.awt.event.InputEvent)
jintellitype.registerSwingHotKey(3, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK, 'C');

// Remove a hotkey by its identifier
jintellitype.unregisterHotKey(1);
```

| Key     | In a string         | Constant      | Swing modifier    |
|---------|---------------------|---------------|-------------------|
| Alt     | `ALT`               | `MOD_ALT`     | `ALT_DOWN_MASK`   |
| Control | `CTRL` or `CONTROL` | `MOD_CONTROL` | `CTRL_DOWN_MASK`  |
| Shift   | `SHIFT`             | `MOD_SHIFT`   | `SHIFT_DOWN_MASK` |
| Windows | `WIN`               | `MOD_WIN`     | `META_DOWN_MASK`  |

To use a key without modifiers, pass `0` as the modifier, or just the key name as the string (`"F11"`).

**Key names.** Strings accept letters, digits, `F1`-`F24`, and names such as `ENTER`, `SPACE`, `ESCAPE`, `PAGE_UP`, `LEFT`, `INSERT`, `DELETE`, `PRINTSCREEN` and `NUMPAD0`-`NUMPAD9`.

**Key codes.** The `int` key code is a [Windows virtual-key code](https://learn.microsoft.com/en-us/windows/win32/inputdev/virtual-key-codes), which matches the Java character only for `'A'`-`'Z'` (uppercase) and `'0'`-`'9'`. For other keys, the string form is easier.

**Punctuation** *(1.6.0 and later)*. Punctuation can be written literally in strings, using the US keyboard layout. Because `+` is the separator, that key must be spelled out:

```java
jintellitype.registerHotKey(4, "CTRL+ALT+-");
jintellitype.registerHotKey(5, "CTRL+ALT+,");
jintellitype.registerHotKey(6, "CTRL+ALT+PLUS");
```

**Handling failures** *(1.6.0 and later)*. Windows refuses a hotkey if the combination is already taken. Registration then throws a `JIntellitypeException`, so your application can tell the user or try another combination:

```java
try {
    jintellitype.registerHotKey(7, "CTRL+ALT+K");
} catch (JIntellitypeException ex) {
    System.err.println(ex.getMessage());
    // Could not register hotkey 7: the combination is already registered (Windows error 1409)
}
```

> [!WARNING]
> Versions up to 1.5.6 ignore these failures silently. In every version, an unrecognized key name in a string is ignored rather than reported, so check your spelling.

### Handling media keys

An `IntellitypeListener` receives a command code to compare with the `APPCOMMAND_*` constants. No registration is needed:

```java
jintellitype.addIntellitypeListener(command -> {
    switch (command) {
        case JIntellitype.APPCOMMAND_MEDIA_PLAY_PAUSE:
            player.togglePlayback();
            break;
        case JIntellitype.APPCOMMAND_MEDIA_NEXTTRACK:
            player.next();
            break;
        default:
            break;
    }
});
```

| Group       | Constants (prefixed with `APPCOMMAND_`)                                                |
|-------------|----------------------------------------------------------------------------------------|
| Media       | `MEDIA_PLAY_PAUSE`, `MEDIA_STOP`, `MEDIA_NEXTTRACK`, `MEDIA_PREVIOUSTRACK`             |
| Volume      | `VOLUME_UP`, `VOLUME_DOWN`, `VOLUME_MUTE`                                              |
| Browser     | `BROWSER_BACKWARD`, `BROWSER_FORWARD`, `BROWSER_REFRESH`, `BROWSER_HOME`, and others   |
| Application | `LAUNCH_MAIL`, `LAUNCH_MEDIA_SELECT`, `LAUNCH_APP1`, `LAUNCH_APP2`                     |

[`JIntellitypeConstants`](src/main/java/com/melloware/jintellitype/JIntellitypeConstants.java) has the full list, including microphone, editing and mail commands.

> [!NOTE]
> Both kinds of listener are called on the Swing event dispatch thread. You can update Swing components directly, but move slow work to another thread. JavaFX applications should use `Platform.runLater`.

### Detecting a running instance

To keep users from starting your application twice, check for an open AWT or Swing frame with your window's exact title. Do this before showing your own window:

```java
if (JIntellitype.checkInstanceAlreadyRunning("My Application")) {
    System.exit(1);
}
```

### Cleaning up

Call `cleanUp()` once, when your application exits. It stops the native thread and releases its hotkeys. Until then, that thread keeps the JVM alive, so an application without a window must call `cleanUp()` or `System.exit()` to end. Don't register more hotkeys after cleaning up.

## Troubleshooting

**My hotkey does nothing.** Another application or Windows may already own the combination. Since 1.6.0 this throws a `JIntellitypeException`; earlier versions fail silently. Try a different combination, and check the spelling of the key name.

**Media keys aren't detected.** Keyboard software such as Microsoft IntelliType (`itype.exe`) can intercept these keys before JIntellitype sees them. Try closing it.

**Java warns about restricted native access.** Java 24 and later print this warning when a library loads or calls native code, so it also appears without the DLL. Start your application with `--enable-native-access=ALL-UNNAMED` to allow it.

**`JIntellitypeException`: could not load the DLL.** This only applies before Java 25. Check that the user can write to the extraction directory described in [Installation](#installation), and that the JVM is x86 or x64. Native ARM64 JVMs are not supported by the DLLs.

## Building from Source

You need JDK 25 or higher and [Apache Maven](https://maven.apache.org/).

```bash
git clone https://github.com/melloware/jintellitype.git
cd jintellitype
mvn clean verify
```

The JAR is written to `target/`. It is a multi-release JAR: the main classes still target Java 8, and [`src/main/java25`](src/main/java25) holds the `NativeBridge` that replaces the JNI one on Java 25 and later. Run the build on Windows to include the native tests, which run against both versions and are skipped on other platforms.

Maven packages the prebuilt DLLs in [`src/main/resources`](src/main/resources/com/melloware/jintellitype/windows) and does not compile the native code. If you change the sources in [`src/main/cpp`](src/main/cpp), rebuild both DLLs with [`build.sh`](src/main/cpp/build.sh), which uses MinGW-w64 and can run in Docker. The command is at the top of the script.

## Releasing

*For maintainers.* Releases run from GitHub Actions:

1. Open the **Actions** tab, select the **Release** workflow and click **Run workflow**.
2. Choose the `master` branch, then enter the version to release (e.g. `1.6.1`) and the next development version (e.g. `1.6.2-SNAPSHOT`).

The workflow sets the version, pushes a tag, publishes to Maven Central, creates the GitHub release and commits the next development version.

## Contributing

Contributions are welcome. Please [open an issue](https://github.com/melloware/jintellitype/issues) to discuss major changes before you start, and run `mvn clean verify` before submitting a pull request.

## Support

- Report bugs and request features in [GitHub Issues](https://github.com/melloware/jintellitype/issues).
- Visit [Melloware](https://www.melloware.com/) for more information.

If JIntellitype is useful to you, please consider supporting its development ❤️

[![GitHub Sponsors](https://img.shields.io/badge/GitHub-FFDD00?style=for-the-badge&logo=github&logoColor=black)](https://github.com/sponsors/melloware)
[![PayPal](https://img.shields.io/badge/PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white)](https://www.paypal.me/mellowareinc)

## License

JIntellitype is licensed under the [Apache License 2.0](license.txt).
