package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

final class Core10 {
   private Core10() {
   }

   static Map<String, Core04> read(Path file) throws IOException {
      Properties data = new Properties();

      try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
         data.load(in);
      }

      Map<String, Core04> all = new LinkedHashMap<>();

      for (String key : data.stringPropertyNames()) {
         all.put(key, decode(data.getProperty(key)));
      }

      return all;
   }

   private static Core04 decode(String value) {
      String[] p = value.split("\\|", -1);
      return new Core04(p[0].equals("PREMIUM"), p[1], p[2], part(p, 3), part(p, 4), part(p, 5), part(p, 6).equals("1"));
   }

   private static String part(String[] parts, int i) {
      return parts.length > i ? parts[i] : "";
   }
}
