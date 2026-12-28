package dev.dynastudio.superlogin.core;

import at.favre.lib.crypto.bcrypt.BCrypt;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Base64.Decoder;
import java.util.Base64.Encoder;
import java.util.concurrent.Semaphore;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class Core19 {
   private static final int ITERATIONS = 600000;
   private static final SecureRandom RANDOM = new SecureRandom();
   private static final Semaphore HASHING = new Semaphore(Math.max(1, Runtime.getRuntime().availableProcessors() - 1), true);

   public static String hash(String password) {
      byte[] salt = new byte[16];
      RANDOM.nextBytes(salt);
      HASHING.acquireUninterruptibly();

      byte[] key;
      try {
         key = derive(password, salt, 600000);
      } finally {
         HASHING.release();
      }

      Encoder b64 = Base64.getEncoder();
      return "600000:" + b64.encodeToString(salt) + ":" + b64.encodeToString(key);
   }

   public static boolean isLegacy(String stored) {
      return stored.startsWith("$") || stored.startsWith("pbkdf2_sha256$");
   }

   public static boolean supported(String stored) {
      return stored.matches("\\$2[aby]\\$\\d\\d\\$.{53}")
         || stored.matches("\\$SHA(256|512)?\\$[^$|]+\\$[^$|]+(\\$AUTHME)?")
         || stored.matches("pbkdf2_sha256\\$\\d{1,7}\\$[^$|]+\\$[0-9a-fA-F]+")
         || stored.matches("\\d{1,7}:[^:|]+:[^:|]+");
   }

   public static boolean verify(String password, String stored) {
      if (!supported(stored)) {
         return false;
      } else {
         HASHING.acquireUninterruptibly();

         boolean var2;
         try {
            var2 = check(password, stored);
         } finally {
            HASHING.release();
         }

         return var2;
      }
   }

   private static boolean check(String password, String stored) {
      try {
         if (stored.startsWith("$2")) {
            return BCrypt.verifyer().verify(password.toCharArray(), stored.toCharArray()).verified;
         } else {
            String[] p = stored.split(isLegacy(stored) ? "\\$" : ":");
            if (stored.startsWith("$SHA")) {
               return verifySha(password, p[1], p[2], p[3]);
            } else {
               Decoder b64 = Base64.getDecoder();
               if (p[0].equals("pbkdf2_sha256")) {
                  byte[] expected = HexFormat.of().parseHex(p[3]);
                  byte[] salt = p[2].getBytes(StandardCharsets.UTF_8);
                  return MessageDigest.isEqual(expected, derive(password, salt, Integer.parseInt(p[1]), expected.length * 8));
               } else {
                  return MessageDigest.isEqual(b64.decode(p[2]), derive(password, b64.decode(p[1]), Integer.parseInt(p[0])));
               }
            }
         }
      } catch (IllegalArgumentException var6) {
         return false;
      }
   }

   private static boolean verifySha(String password, String kind, String first, String second) {
      String algorithm = kind.equals("SHA512") ? "SHA-512" : "SHA-256";
      int length = kind.equals("SHA512") ? 128 : 64;
      if (kind.equals("SHA") && (first.length() == 128 || second.length() == 128)) {
         algorithm = "SHA-512";
         length = 128;
      }

      boolean hashFirst = first.length() == length;
      String hash = hashFirst ? first : second;
      String salt = hashFirst ? second : first;
      String actual = hex(algorithm, hex(algorithm, password) + salt);
      return MessageDigest.isEqual(actual.getBytes(StandardCharsets.UTF_8), hash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
   }

   static String hex(String algorithm, String text) {
      try {
         return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8)));
      } catch (GeneralSecurityException var3) {
         throw new IllegalStateException(var3);
      }
   }

   private static byte[] derive(String password, byte[] salt, int iterations) {
      return derive(password, salt, iterations, 256);
   }

   private static byte[] derive(String password, byte[] salt, int iterations, int bits) {
      try {
         PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, bits);
         return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
      } catch (GeneralSecurityException var5) {
         throw new IllegalStateException(var5);
      }
   }
}
