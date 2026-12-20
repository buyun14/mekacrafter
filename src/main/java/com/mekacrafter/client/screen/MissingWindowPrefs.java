package com.mekacrafter.client.screen;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mekacrafter.util.ModLog;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.neoforged.fml.loading.FMLPaths;

public final class MissingWindowPrefs {
   public static final int UNSET = Integer.MAX_VALUE;
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("mekacrafter-client.json");
   private static boolean loaded;
   private static int x = Integer.MAX_VALUE;
   private static int y = Integer.MAX_VALUE;
   private static boolean pinned;

   private MissingWindowPrefs() {
   }

   public static int x() {
      load();
      return x;
   }

   public static int y() {
      load();
      return y;
   }

   public static boolean pinned() {
      load();
      return pinned;
   }

   public static void update(int newX, int newY, boolean newPinned) {
      load();
      if (x != newX || y != newY || pinned != newPinned) {
         x = newX;
         y = newY;
         pinned = newPinned;
         save();
      }
   }

   private static void load() {
      if (!loaded) {
         loaded = true;
         if (Files.isRegularFile(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE)) {
               JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
               JsonObject window = root.getAsJsonObject("missing_window");
               if (window != null) {
                  x = window.has("x") ? window.get("x").getAsInt() : Integer.MAX_VALUE;
                  y = window.has("y") ? window.get("y").getAsInt() : Integer.MAX_VALUE;
                  pinned = window.has("pinned") && window.get("pinned").getAsBoolean();
               }
            } catch (IOException | RuntimeException e) {
               ModLog.warn("Could not read {}: {}", FILE, e.toString());
            }
         }
      }
   }

   private static void save() {
      JsonObject window = new JsonObject();
      window.addProperty("x", x);
      window.addProperty("y", y);
      window.addProperty("pinned", pinned);
      JsonObject root = new JsonObject();
      root.add("missing_window", window);

      try {
         Files.createDirectories(FILE.getParent());

         try (Writer writer = Files.newBufferedWriter(FILE)) {
            GSON.toJson(root, writer);
         }
      } catch (IOException e) {
         ModLog.warn("Could not write {}: {}", FILE, e.toString());
      }
   }
}
