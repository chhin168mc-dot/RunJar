package dev.dynastudio.superlogin.core;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

interface Core02 {
   Core04 get(String var1);

   boolean insert(String var1, Core04 var2);

   void put(String var1, Core04 var2);

   boolean delete(String var1);

   Map<String, Core04> find(Core02.Field var1, String var2);

   long count(Core02.Field var1, String var2);

   Map<String, Core04> all();

   void backup(Path var1) throws SQLException;

   void close();

   public static enum Field {
      MOJANG,
      UUID,
      IP;
   }
}
