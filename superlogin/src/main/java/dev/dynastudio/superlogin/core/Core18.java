package dev.dynastudio.superlogin.core;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

final class Core18 implements Core02 {
   private static final String COLUMNS = "name_key,name,premium,password,ip,mojang_uuid,data_uuid,any_case";
   private static final long CHECK_AFTER_NANOS = TimeUnit.SECONDS.toNanos(30L);
   private static final int WAIT_SECONDS = 10;
   private final Core18.Connector connector;
   private final boolean sqlite;
   private final String table;
   private final int size;
   private final Semaphore slots;
   private final ArrayDeque<Core18.Idle> idle = new ArrayDeque<>();
   private volatile boolean closed;

   static Core18 sqlite(Path file, String journal, String synchronous, int busyMillis) throws SQLException {
      Core18 store = new Core18(() -> Core03.sqlite(file.toString(), journal, synchronous, busyMillis), true, Core03.table("accounts"), 1);
      store.create(
         "CREATE TABLE IF NOT EXISTS "
            + store.table
            + " (name_key TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, premium INTEGER NOT NULL, password TEXT NOT NULL, ip TEXT NOT NULL, mojang_uuid TEXT NOT NULL, data_uuid TEXT NOT NULL, any_case INTEGER NOT NULL)",
         "CREATE INDEX IF NOT EXISTS accounts_ip ON " + store.table + " (ip)",
         "CREATE INDEX IF NOT EXISTS accounts_mojang ON " + store.table + " (mojang_uuid)",
         "CREATE INDEX IF NOT EXISTS accounts_uuid ON " + store.table + " (data_uuid)"
      );
      return store;
   }

   static Core18 mysql(Core09 settings) throws SQLException {
      Core18 store = new Core18(
         () -> Core03.mysql(settings), false, Core03.table(settings.get("mysql.table")), Math.max(1, Math.min(32, settings.number("mysql.pool-size")))
      );
      store.create(
         "CREATE TABLE IF NOT EXISTS "
            + store.table
            + " (name_key VARCHAR(64) NOT NULL PRIMARY KEY, name VARCHAR(32) NOT NULL, premium TINYINT NOT NULL, password VARCHAR(255) NOT NULL, ip VARCHAR(64) NOT NULL, mojang_uuid VARCHAR(36) NOT NULL, data_uuid VARCHAR(36) NOT NULL, any_case TINYINT NOT NULL, INDEX (ip), INDEX (mojang_uuid), INDEX (data_uuid)) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin"
      );
      return store;
   }

   private Core18(Core18.Connector connector, boolean sqlite, String table, int size) {
      this.connector = connector;
      this.sqlite = sqlite;
      this.table = table;
      this.size = size;
      this.slots = new Semaphore(size, true);
   }

   private void create(String... statements) {
      this.run(false, c -> {
         Object var9;
         try (Statement s = c.createStatement()) {
            for (String sql : statements) {
               s.execute(sql);
            }

            var9 = null;
         }

         return var9;
      });
   }

   void insertAll(Map<String, Core04> accounts) {
      this.run(false, c -> {
         c.setAutoCommit(false);

         try {
            for (Entry<String, Core04> e : accounts.entrySet()) {
               this.write(c, this.sqlite ? "INSERT OR IGNORE" : "INSERT IGNORE", "", e.getKey(), e.getValue());
            }

            c.commit();
         } catch (RuntimeException | SQLException var8) {
            c.rollback();
            throw var8;
         } finally {
            c.setAutoCommit(true);
         }

         return null;
      });
   }

   @Override
   public void close() {
      this.closed = true;
      boolean drained = false;

      try {
         drained = this.slots.tryAcquire(this.size, 10L, TimeUnit.SECONDS);
      } catch (InterruptedException var3) {
         Thread.currentThread().interrupt();
      }

      this.drain();
      if (drained) {
         this.slots.release(this.size);
      }
   }

   private void drain() {
      synchronized (this.idle) {
         this.idle.forEach(i -> discard(i.connection()));
         this.idle.clear();
      }
   }

   private <T> T run(boolean retry, Core18.Work<T> work) {
      try {
         if (!this.slots.tryAcquire(10L, TimeUnit.SECONDS)) {
            throw this.failure("all connections are busy", null);
         }
      } catch (InterruptedException var30) {
         Thread.currentThread().interrupt();
         throw this.failure("interrupted", var30);
      }

      try {
         while (!this.closed) {
            Connection c = this.borrow();
            boolean broken = false;

            try {
               return work.run(c);
            } catch (SQLException var31) {
               broken = !alive(c);
               if (broken) {
                  this.drain();
               }

               if (!broken || !retry) {
                  throw var31;
               }

               retry = false;
            } finally {
               if (!broken && !this.closed) {
                  synchronized (this.idle) {
                     this.idle.addFirst(new Core18.Idle(c, System.nanoTime()));
                  }
               } else {
                  discard(c);
               }
            }
         }

         throw this.failure("storage is closed", null);
      } catch (SQLException var33) {
         throw this.failure(var33.getMessage(), var33);
      } finally {
         this.slots.release();
      }
   }

   private Connection borrow() throws SQLException {
      Core18.Idle next;
      synchronized (this.idle) {
         next = this.idle.pollFirst();
      }

      if (next != null) {
         if (System.nanoTime() - next.since() < CHECK_AFTER_NANOS || alive(next.connection())) {
            return next.connection();
         }

         discard(next.connection());
      }

      return this.connector.open();
   }

   private static boolean alive(Connection c) {
      try {
         return c.isValid(2);
      } catch (SQLException var2) {
         return false;
      }
   }

   private static void discard(Connection c) {
      try {
         c.close();
      } catch (SQLException var2) {
      }
   }

   private IllegalStateException failure(String message, Throwable cause) {
      return new IllegalStateException((this.sqlite ? "SQLite: " : "MySQL: ") + message, cause);
   }

   private Map<String, Core04> query(String where, String value) {
      return this.run(
         true,
         c -> {
            Object var13;
            try (PreparedStatement s = c.prepareStatement("SELECT name_key,name,premium,password,ip,mojang_uuid,data_uuid,any_case FROM " + this.table + where)) {
               if (value != null) {
                  s.setString(1, value);
               }

               Map<String, Core04> found = new LinkedHashMap<>();

               try (ResultSet r = s.executeQuery()) {
                  while (r.next()) {
                     found.put(
                        r.getString(1),
                        new Core04(r.getInt(3) != 0, r.getString(2), r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getInt(8) != 0)
                     );
                  }
               }

               var13 = found;
            }

            return (Map<String, Core04>)var13;
         }
      );
   }

   private int write(Connection c, String verb, String suffix, String key, Core04 a) throws SQLException {
      int var7;
      try (PreparedStatement s = c.prepareStatement(
            verb + " INTO " + this.table + " (name_key,name,premium,password,ip,mojang_uuid,data_uuid,any_case) VALUES (?,?,?,?,?,?,?,?)" + suffix
         )) {
         s.setString(1, key);
         s.setString(2, a.name());
         s.setInt(3, a.premium() ? 1 : 0);
         s.setString(4, a.hash());
         s.setString(5, a.ip());
         s.setString(6, a.mojang());
         s.setString(7, a.uuid());
         s.setInt(8, a.anyCase() ? 1 : 0);
         var7 = s.executeUpdate();
      }

      return var7;
   }

   @Override
   public Core04 get(String key) {
      return this.query(" WHERE name_key=?", key).get(key);
   }

   @Override
   public boolean insert(String key, Core04 account) {
      return this.run(false, c -> {
         if (this.sqlite) {
            return this.write(c, "INSERT OR IGNORE", "", key, account) > 0;
         } else {
            try {
               this.write(c, "INSERT", "", key, account);
               return true;
            } catch (SQLException var5) {
               if (var5.getSQLState() != null && var5.getSQLState().startsWith("23")) {
                  return false;
               } else {
                  throw var5;
               }
            }
         }
      });
   }

   @Override
   public void put(String key, Core04 account) {
      this.run(
         false,
         c -> {
            if (this.sqlite) {
               this.write(c, "INSERT OR REPLACE", "", key, account);
            } else {
               this.write(
                  c,
                  "INSERT",
                  " ON DUPLICATE KEY UPDATE name=VALUES(name), premium=VALUES(premium), password=VALUES(password), ip=VALUES(ip), mojang_uuid=VALUES(mojang_uuid), data_uuid=VALUES(data_uuid), any_case=VALUES(any_case)",
                  key,
                  account
               );
            }

            return null;
         }
      );
   }

   @Override
   public boolean delete(String key) {
      return this.run(false, c -> {
         Boolean t$;
         try (PreparedStatement s = c.prepareStatement("DELETE FROM " + this.table + " WHERE name_key=?")) {
            s.setString(1, key);
            t$ = s.executeUpdate() > 0;
         }

         return t$;
      });
   }

   @Override
   public Map<String, Core04> find(Core02.Field field, String value) {
      return this.query(" WHERE " + column(field) + "=?", value);
   }

   @Override
   public long count(Core02.Field field, String value) {
      return this.run(true, c -> {
         Long x2;
         try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM " + this.table + " WHERE " + column(field) + "=?")) {
            s.setString(1, value);

            try (ResultSet r = s.executeQuery()) {
               x2 = r.next() ? r.getLong(1) : 0L;
            }
         }

         return x2;
      });
   }

   private static String column(Core02.Field field) {
      return field == Core02.Field.MOJANG ? "mojang_uuid" : (field == Core02.Field.UUID ? "data_uuid" : "ip");
   }

   boolean isEmpty() {
      return this.run(true, c -> {
         Boolean x2;
         try (
            PreparedStatement s = c.prepareStatement("SELECT 1 FROM " + this.table + " LIMIT 1");
            ResultSet r = s.executeQuery();
         ) {
            x2 = !r.next();
         }

         return x2;
      });
   }

   @Override
   public Map<String, Core04> all() {
      return this.query("", null);
   }

   @Override
   public void backup(Path target) throws SQLException {
      if (!this.sqlite) {
         throw new SQLException("Back up MySQL with mysqldump or mariadb-dump");
      } else {
         this.run(false, c -> {
            Object t$;
            try (PreparedStatement s = c.prepareStatement("VACUUM INTO ?")) {
               s.setString(1, target.toString());
               s.execute();
               t$ = null;
            }

            return t$;
         });
      }
   }

   private interface Connector {
      Connection open() throws SQLException;
   }

   private static record Idle(Connection connection, long since) {
   }

   private interface Work<T> {
      T run(Connection var1) throws SQLException;
   }
}
