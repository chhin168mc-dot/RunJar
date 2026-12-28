package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class Core05 {
   private final Core14 accounts;
   private final Core09 settings;
   private int added;
   private int skipped;
   private int unsupported;

   Core05(Core14 accounts, Core09 settings) {
      this.accounts = accounts;
      this.settings = settings;
   }

   Core05.Count run(String source, String location, Path dir) throws IOException, SQLException {
      Path file = dir.resolve(location);
      if (source.equals("file")) {
         if (!Files.isRegularFile(file)) {
            throw new IOException("File not found: " + file);
         }

         Core10.read(file).forEach((key, a) -> {
            if (this.accounts.get(a.name()) == null && this.accounts.create(a)) {
               this.added++;
            } else {
               this.skipped++;
            }
         });
      } else {
         boolean sqlite = location.toLowerCase(Locale.ROOT).endsWith(".db");
         if (sqlite && !Files.isRegularFile(file)) {
            throw new IOException("File not found: " + file);
         }

         String table = Core03.table(sqlite ? source : location);

         try (
            Connection c = sqlite ? Core03.sqlite(file.toString()) : Core03.mysql(this.settings);
            Statement statement = c.createStatement();
            ResultSet rows = statement.executeQuery("SELECT * FROM " + table);
         ) {
            ResultSetMetaData meta = rows.getMetaData();

            while (rows.next()) {
               Map<String, String> row = new HashMap<>();

               for (int i = 1; i <= meta.getColumnCount(); i++) {
                  String value = rows.getString(i);
                  row.put(meta.getColumnLabel(i).toLowerCase(Locale.ROOT), value == null ? "" : value.trim());
               }

               this.add(source.equals("authme") ? authme(row) : nlogin(row));
            }
         }
      }

      return new Core05.Count(this.added, this.skipped, this.unsupported);
   }

   private void add(Core04 a) {
      if (a == null || !a.name().matches("[A-Za-z0-9_.]{1,32}")) {
         this.skipped++;
      } else if (!a.premium() && !Core19.supported(a.hash())) {
         this.unsupported++;
      } else if (this.accounts.get(a.name()) == null && this.accounts.create(a)) {
         this.added++;
      } else {
         this.skipped++;
      }
   }

   static Core04 authme(Map<String, String> row) {
      String username = row.getOrDefault("username", "");
      String real = row.getOrDefault("realname", "");
      boolean known = real.equalsIgnoreCase(username) && !real.isEmpty();
      String hash = row.getOrDefault("password", "");
      return new Core04(false, known ? real : username, hash, row.getOrDefault("ip", ""), "", "", !known);
   }

   static Core04 nlogin(Map<String, String> row) {
      String name = row.getOrDefault("last_name", "");
      String hash = row.getOrDefault("password", "");
      String mojang = uuid(row.getOrDefault("mojang_id", ""));
      String flag = row.getOrDefault("premium", "").toLowerCase(Locale.ROOT);
      boolean premium = !mojang.isEmpty() && (flag.equals("1") || flag.equals("true") || hash.isEmpty());
      return !premium && hash.isEmpty()
         ? null
         : new Core04(
            premium, name, premium ? "" : hash, row.getOrDefault("last_ip", ""), premium ? mojang : "", uuid(row.getOrDefault("unique_id", "")), false
         );
   }

   static String uuid(String value) {
      String hex = value.replace("-", "");
      return !hex.matches("[0-9a-fA-F]{32}") ? "" : UUID.fromString(hex.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5")).toString();
   }

   static record Count(int added, int skipped, int unsupported) {
   }
}
