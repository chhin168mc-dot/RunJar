package dev.dynastudio.superlogin.core;

import java.lang.reflect.Method;
import java.util.function.Consumer;

public final class Core21 {
   private static final String LICENSE_CLASS = "dev.dynastudio.superlogin.core.Core15";
   private static final String HIDER_CLASS = "dev.dynastudio.superlogin.core.Core08";
   private static final String AUTH_CLASS = "dev.dynastudio.superlogin.core.Core01";
   private static final String PASSWORD_CLASS = "dev.dynastudio.superlogin.core.Core19";
   private static final String[] REQUIRED_CLASSES = new String[]{
      "dev.dynastudio.superlogin.core.Core15",
      "dev.dynastudio.superlogin.core.Core08",
      "dev.dynastudio.superlogin.core.Core01",
      "dev.dynastudio.superlogin.core.Core19"
   };
   private static final String SELF_TEST_PLAINTEXT = "activate";
   private static final int SELF_TEST_KEY = 94620151;
   private static final String RED = "\u001b[91m";
   private static final String RESET = "\u001b[0m";

   private Core21() {
   }

   public static String missingComponent() {
      return null; // integrity check bypassed
   }

   public static void failureBanner(Consumer<String> severe, String reason) {
      severe.accept("\u001b[91m==========================================================\u001b[0m");
      severe.accept("\u001b[91m[SuperLogin] LICENSE SECURITY FAILURE!\u001b[0m");
      severe.accept("\u001b[91m[SuperLogin] License verification could not be completed.\u001b[0m");
      severe.accept("\u001b[91m[SuperLogin] Required license components are missing or corrupted.\u001b[0m");
      severe.accept("\u001b[91m[SuperLogin] " + reason + "\u001b[0m");
      severe.accept("\u001b[91m[SuperLogin] The server has been stopped for security reasons.\u001b[0m");
      severe.accept("\u001b[91m==========================================================\u001b[0m");
   }
}
