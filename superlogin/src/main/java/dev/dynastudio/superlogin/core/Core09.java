package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Properties;
import java.util.Map.Entry;

public final class Core09 {
   private final Path dir;
   private volatile Properties config;
   private volatile Properties messages;

   public Core09(Path dir) throws IOException {
      this.dir = dir;
      Files.createDirectories(dir);
      this.config = load(dir, "config.properties");
      retireOldLang(dir.resolve("lang.properties"));
      this.messages = load(dir, "lang.properties");
   }

   private static void retireOldLang(Path file) throws IOException {
      if (Files.exists(file)) {
         Properties p = new Properties();

         try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
         }

         if (!"3".equals(p.getProperty("lang-version"))) {
            Files.move(file, file.resolveSibling("lang.properties.old"), StandardCopyOption.REPLACE_EXISTING);
         }
      }
   }

   private static Properties load(Path dir, String name) throws IOException {
      Properties p = new Properties();

      try (
         InputStream in = Core09.class.getResourceAsStream("/" + name);
         Reader r = new InputStreamReader(in, StandardCharsets.UTF_8);
      ) {
         p.load(r);
      }

      Path file = dir.resolve(name);
      if (!Files.exists(file)) {
         try (InputStream in = Core09.class.getResourceAsStream("/" + name)) {
            Files.copy(in, file);
         }
      }

      try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
         p.load(r);
      }

      return p;
   }

   public void reload() throws IOException {
      Properties newConfig = load(this.dir, "config.properties");
      Properties newMessages = load(this.dir, "lang.properties");

      for (String key : new String[]{
         "login-timeout-seconds",
         "max-attempts",
         "block-minutes",
         "min-password-length",
         "max-accounts-per-ip",
         "session-minutes",
         "backend-check-seconds",
         "retry-window-seconds",
         "cache.max-size",
         "cache.expire-minutes"
      }) {
         String value = newConfig.getProperty(key).trim();
         if (!value.matches("\\d{1,6}") || key.equals("login-timeout-seconds") && Integer.parseInt(value) == 0) {
            throw new IOException(key + " has a wrong value: " + value);
         }
      }

      this.config = newConfig;
      this.messages = newMessages;
   }

   public boolean bedrockAutoLogin() {
      return this.get("bedrock-auto-login").equalsIgnoreCase("true");
   }

   public String get(String key) {
      return this.config.getProperty(key).trim();
   }

   public String sound(String key) {
      String value = this.config.getProperty("sound." + key);
      return value != null && !value.isBlank() ? value.trim() : null;
   }

   public int number(String key) {
      return Integer.parseInt(this.get(key));
   }

   public String message(String key) {
      return this.messages.getProperty(key, key).replace('&', '§').replace("{min}", this.get("min-password-length"));
   }

   public String message(String key, Map<String, String> values) {
      String text = this.message(key);

      for (Entry<String, String> value : values.entrySet()) {
         text = text.replace("{" + value.getKey() + "}", value.getValue());
      }

      return text;
   }

   public String chat(String key, Map<String, String> values) {
      String text = this.message(key, values);
      return text.startsWith("§8§m") ? text : this.message("prefix") + text;
   }
}
