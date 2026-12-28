package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;

public final class Core13 {
   private static final String CENTRAL = "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/";

   private Core13() {
   }

   public static Path sqlite(Path dataDir) throws IOException {
      Properties p = new Properties();

      try (InputStream in = Core13.class.getResourceAsStream("/sqlite.properties")) {
         if (in == null) {
            throw new IOException("sqlite.properties is missing: build the jar with Maven");
         }

         p.load(in);
      }

      String version = p.getProperty("version");
      String file = "sqlite-jdbc-" + version + ".jar";
      return fetch(
         URI.create("https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/" + version + "/" + file),
         dataDir.resolve("libs").resolve(file),
         p.getProperty("sha256")
      );
   }

   static Path fetch(URI source, Path target, String sha256) throws IOException {
      if (Files.exists(target) && sha256(target).equalsIgnoreCase(sha256)) {
         return target;
      } else {
         Files.createDirectories(target.getParent());
         Path part = target.resolveSibling(target.getFileName() + ".part");

         Path var17;
         try {
            URLConnection connection = source.toURL().openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);

            try (InputStream in = connection.getInputStream()) {
               Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
            }

            if (!sha256(part).equalsIgnoreCase(sha256)) {
               throw new IOException("checksum does not match");
            }

            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            var17 = target;
         } catch (IOException var15) {
            throw new IOException(
               "Cannot download " + source + " (" + var15.getMessage() + "). Without internet, download it yourself and save it as " + target, var15
            );
         } finally {
            Files.deleteIfExists(part);
         }

         return var17;
      }
   }

   private static String sha256(Path file) throws IOException {
      try {
         String var8;
         try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) > 0) {
               digest.update(buffer, 0, n);
            }

            var8 = HexFormat.of().formatHex(digest.digest());
         }

         return var8;
      } catch (NoSuchAlgorithmException var7) {
         throw new IllegalStateException(var7);
      }
   }
}
