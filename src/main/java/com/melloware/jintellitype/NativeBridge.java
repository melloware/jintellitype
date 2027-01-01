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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Calls Windows through JNI and the JIntellitype DLL. Java 25 and higher use the
 * version of this class in src/main/java25 instead, which needs no DLL. Keep the
 * package-private methods of both versions the same.
 */
final class NativeBridge {

   private final JIntellitype owner;

   NativeBridge(JIntellitype owner) {
      this.owner = owner;
   }

   void initialize() {
      owner.initializeLibrary();
   }

   void registerHotKey(int identifier, int modifier, int keycode) {
      owner.regHotKey(identifier, modifier, keycode);
   }

   void unregisterHotKey(int identifier) {
      owner.unregHotKey(identifier);
   }

   void terminate() {
      owner.terminate();
   }

   boolean isRunning(String appName) {
      return owner.isRunning(appName);
   }

   /**
    * Loads the DLL, extracting it from the JAR if needed.
    * <p>
    * @return true if the DLL was loaded, false if this is not Windows
    */
   static boolean load() {
       
       if (!JIntellitype.isJIntellitypeSupported()) {
           return false;
       }
       
       boolean is64bit = System.getProperty("os.arch", "unknown").contains("64");
       String libraryName = is64bit ? "JIntellitype64.dll" : "JIntellitype.dll";
       File configDir = Paths.get(System.getProperty("user.home", ""), "AppData", "Local").toFile();
       if (!configDir.exists()) {
           configDir = new File(System.getProperty("java.io.tmpdir", System.getProperty("user.dir", "")));
       }
       
       File extractedLibrary = Paths.get(configDir.getAbsolutePath(), "jintellitype", Main.getProjectVersion(),
           libraryName)
           .toFile();
       
       try {
           System.load(extractedLibrary.getAbsolutePath());
       } catch (Throwable throwable) {
           try {
               fromJarToFs("com/melloware/jintellitype/windows/" + libraryName, extractedLibrary.getAbsolutePath());
               System.load(extractedLibrary.getAbsolutePath());
           } catch (Throwable exAllFailed) {
               String message = String.format("Could not load JIntellitype.dll from local file system (%s) or from inside JAR.", extractedLibrary.getAbsolutePath());
               throw new JIntellitypeException(message, exAllFailed);
           }
       }
       
       return true;
   }

   /**
    * Pulls a file out of the JAR and puts it on the File Path.
    * <p>
    * @param jarPath the path to the JAR
    * @param filePath the file path to extract to
    * @throws IOException if any IO error occurs
    */
   private static void fromJarToFs(String jarPath, String filePath) throws IOException {
      InputStream is = null;
      OutputStream os = null;
      try {
         File file = new File(filePath);
         if (file.exists() && !file.delete()) {
            throw new IOException("Could not delete file: " + filePath);
         }
         if (!file.getParentFile().exists() && !file.getParentFile().mkdirs()) {
            throw new IOException("Could not create dirs for file: " + filePath);
         }

         ClassLoader loader = Thread.currentThread().getContextClassLoader();
         if (loader == null)
            loader = ClassLoader.getSystemClassLoader();
         is = loader.getResourceAsStream(jarPath);
         if (is == null)
            throw new IOException("Could not find dll resource in JAR");
         os = Files.newOutputStream(Paths.get(filePath));
         byte[] buffer = new byte[8192];
         int bytesRead;
         while ((bytesRead = is.read(buffer)) != -1) {
            os.write(buffer, 0, bytesRead);
         }
      } catch (Exception ex) {
         throw new IOException("FromJarToFileSystem could not load DLL: " + jarPath, ex);
      } finally {
         if (is != null) {
            is.close();
         }
         if (os != null) {
            os.close();
         }
      }
   }
}
