package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class Core14 {
   private final Path dir;
   private final Core09 settings;
   private final LinkedHashMap<String, Core14.Cached> cache = new LinkedHashMap<>(64, 0.75F, true);
   private long writes;
   private volatile Core02 store;

   Core14(Path dir, Core09 settings) {
      this.dir = dir.toAbsolutePath();
      this.settings = settings;
   }

   public synchronized void open() throws IOException {
      if (this.store == null) {
         String kind = this.settings.get("storage").toLowerCase(Locale.ROOT);
         Path file = this.dir.resolve("accounts.properties");
         Path database = this.dir.resolve("superlogin.db");

         try {
            Files.createDirectories(this.dir);
            if (!kind.equals("sqlite") && !kind.equals("file")) {
               if (!kind.equals("mysql")) {
                  throw new IOException("storage must be sqlite or mysql, not " + kind);
               }

               Core18 mysql = Core18.mysql(this.settings);
               if (mysql.isEmpty()) {
                  if (Files.exists(database)) {
                     Core18 local = this.openSqlite(database, "delete");
                     mysql.insertAll(local.all());
                     local.close();
                     this.retire(database, "superlogin.db.moved-to-mysql");
                  } else if (Files.exists(file)) {
                     mysql.insertAll(Core10.read(file));
                     this.retire(file, "accounts.properties.moved-to-mysql");
                  }
               }

               this.store = mysql;
            } else {
               Core18 sqlite = this.openSqlite(database, this.choice("sqlite.journal-mode", "wal", "delete"));
               if (Files.exists(file)) {
                  sqlite.insertAll(Core10.read(file));
                  this.retire(file, "accounts.properties.moved-to-db");
               }

               this.store = sqlite;
            }
         } catch (IllegalStateException | SQLException var6) {
            throw new IOException(var6.getMessage(), var6);
         }
      }
   }

   private Core18 openSqlite(Path file, String journal) throws SQLException, IOException {
      return Core18.sqlite(file, journal, this.choice("sqlite.synchronous", "full", "normal"), this.settings.number("sqlite.busy-timeout-ms"));
   }

   private String choice(String key, String... allowed) throws IOException {
      String value = this.settings.get(key).toLowerCase(Locale.ROOT);

      for (String option : allowed) {
         if (option.equals(value)) {
            return value;
         }
      }

      throw new IOException(key + " must be " + String.join(" or ", allowed) + ", not " + value);
   }

   private void retire(Path file, String name) throws IOException {
      Path target = this.dir.resolve(name);

      for (int n = 1; Files.exists(target); n++) {
         target = this.dir.resolve(name + "." + n);
      }

      Files.move(file, target);
   }

   public synchronized void close() {
      if (this.store != null) {
         this.store.close();
      }

      this.store = null;
      synchronized (this.cache) {
         this.cache.clear();
      }
   }

   Path backup() throws IOException, SQLException {
      Path folder = Files.createDirectories(this.dir.resolve("backups"));
      String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
      Path target = folder.resolve("superlogin-" + stamp + ".db");
      this.store().backup(target);
      return target;
   }

   private Core02 store() {
      Core02 current = this.store;
      if (current == null) {
         throw new IllegalStateException("Account storage is not open");
      } else {
         return current;
      }
   }

   static String key(String name) {
      return name.toLowerCase(Locale.ROOT);
   }

   public Core04 get(String name) {
      String key = key(name);
      synchronized (this.cache) {
         long now = System.nanoTime();
         this.expire(now);
         Core14.Cached hit = this.cache.get(key);
         if (hit != null) {
            hit.used = now;
            return hit.account;
         }
      }

      return this.load(key);
   }

   public Core04 refresh(String name) {
      return this.load(key(name));
   }

   private Core04 load(String key) {
      long seen;
      synchronized (this.cache) {
         seen = this.writes;
      }

      Core04 account = this.store().get(key);
      synchronized (this.cache) {
         if (seen == this.writes) {
            this.remember(key, account);
         }

         return account;
      }
   }

   private void remember(String key, Core04 account) {
      long now = System.nanoTime();
      this.cache.put(key, new Core14.Cached(account, now));
      this.expire(now);
   }

   private void expire(long now) {
      int max = Math.max(1, this.settings.number("cache.max-size"));
      long ttl = TimeUnit.MINUTES.toNanos((long)this.settings.number("cache.expire-minutes"));
      Iterator<Core14.Cached> oldest = this.cache.values().iterator();

      while (oldest.hasNext()) {
         Core14.Cached c = oldest.next();
         if (this.cache.size() <= max && now - c.used <= ttl) {
            return;
         }

         oldest.remove();
      }
   }

   private long startWrite() {
      synchronized (this.cache) {
         return ++this.writes;
      }
   }

   private void endWrite(long ticket, String key, boolean known, Core04 account) {
      synchronized (this.cache) {
         if (known && ticket == this.writes) {
            this.remember(key, account);
         } else {
            this.cache.remove(key);
         }

         this.writes++;
      }
   }

   boolean create(Core04 account) {
      String key = key(account.name());
      long ticket = this.startWrite();
      boolean done = false;

      boolean var6;
      try {
         done = this.store().insert(key, account);
         var6 = done;
      } finally {
         this.endWrite(ticket, key, done, account);
      }

      return var6;
   }

   void save(Core04 account) {
      this.put(key(account.name()), account);
   }

   void put(String key, Core04 account) {
      long ticket = this.startWrite();
      boolean done = false;

      try {
         this.store().put(key, account);
         done = true;
      } finally {
         this.endWrite(ticket, key, done, account);
      }
   }

   boolean delete(String name) {
      String key = key(name);
      long ticket = this.startWrite();
      boolean done = false;

      boolean var7;
      try {
         boolean removed = this.store().delete(key);
         done = true;
         var7 = removed;
      } finally {
         this.endWrite(ticket, key, done, null);
      }

      return var7;
   }

   Map<String, Core04> find(Core02.Field field, String value) {
      return this.store().find(field, value);
   }

   long registeredFrom(String ip) {
      return this.store().count(Core02.Field.IP, ip);
   }

   Map<String, Core04> all() {
      return this.store().all();
   }

   private static final class Cached {
      final Core04 account;
      long used;

      Cached(Core04 account, long used) {
         this.account = account;
         this.used = used;
      }
   }
}
