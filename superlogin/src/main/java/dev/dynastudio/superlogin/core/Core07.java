package dev.dynastudio.superlogin.core;

import java.util.UUID;

public final class Core07 {
   private Core07() {
   }

   public static boolean is(UUID id) {
      try {
         Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
         Object instance = api.getMethod("getInstance").invoke(null);
         return instance != null && (Boolean)api.getMethod("isFloodgatePlayer", UUID.class).invoke(instance, id);
      } catch (LinkageError | ReflectiveOperationException var3) {
         return false;
      }
   }
}
