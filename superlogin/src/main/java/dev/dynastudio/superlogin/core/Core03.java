package dev.dynastudio.superlogin.core;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.Properties;

final class Core03 {
   private Core03() {
   }

   static Connection mysql(Core09 s) throws SQLException {
      Properties p = new Properties();
      p.setProperty("user", s.get("mysql.user"));
      p.setProperty("password", s.get("mysql.password"));
      p.setProperty("sslMode", s.get("mysql.ssl-mode"));
      p.setProperty("allowPublicKeyRetrieval", "true");
      p.setProperty("connectTimeout", "5000");
      p.setProperty("socketTimeout", "10000");
      return connect("org.mariadb.jdbc.Driver", "jdbc:mariadb://" + s.get("mysql.host") + ":" + s.get("mysql.port") + "/" + s.get("mysql.database"), p);
   }

   static Connection sqlite(String path, String journal, String synchronous, int busyMillis) throws SQLException {
      Properties p = new Properties();
      p.setProperty("busy_timeout", Integer.toString(busyMillis));
      p.setProperty("journal_mode", journal);
      p.setProperty("synchronous", synchronous);
      return connect("org.sqlite.JDBC", "jdbc:sqlite:" + path, p);
   }

   static Connection sqlite(String path) throws SQLException {
      Properties p = new Properties();
      p.setProperty("busy_timeout", "5000");
      return connect("org.sqlite.JDBC", "jdbc:sqlite:" + path, p);
   }

   private static Connection connect(String driver, String url, Properties p) throws SQLException {
      try {
         Connection c = ((Driver)Class.forName(driver).getDeclaredConstructor().newInstance()).connect(url, p);
         if (c == null) {
            throw new SQLException("Driver refused " + url);
         } else {
            return c;
         }
      } catch (ReflectiveOperationException var4) {
         throw new SQLException("Database driver missing: " + driver, var4);
      }
   }

   static String table(String name) throws SQLException {
      if (!name.matches("[A-Za-z0-9_]{1,64}")) {
         throw new SQLException("Bad table name: " + name);
      } else {
         return "`" + name + "`";
      }
   }
}
