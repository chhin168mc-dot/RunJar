package dev.dynastudio.superlogin.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Core12 {
   public static byte[] sign(String secret, UUID id, boolean authed) {
      String body = id + ":" + authed;
      return (body + ":" + mac(secret, body)).getBytes(StandardCharsets.UTF_8);
   }

   public static Boolean read(String secret, UUID id, byte[] data) {
      if (secret != null && !secret.isEmpty()) {
         for (boolean authed : new boolean[]{true, false}) {
            if (MessageDigest.isEqual(sign(secret, id, authed), data)) {
               return authed;
            }
         }

         return null;
      } else {
         return null;
      }
   }

   public static byte[] setSpawn(String secret, UUID id) {
      return ("spawn:" + mac(secret, "spawn:" + id)).getBytes(StandardCharsets.UTF_8);
   }

   public static boolean isSetSpawn(String secret, UUID id, byte[] data) {
      return secret != null && !secret.isEmpty() && MessageDigest.isEqual(setSpawn(secret, id), data);
   }

   public static byte[] ack(String secret, UUID id) {
      return ("ack:" + mac(secret, "ack:" + id)).getBytes(StandardCharsets.UTF_8);
   }

   public static boolean isAck(String secret, UUID id, byte[] data) {
      return secret != null && !secret.isEmpty() && MessageDigest.isEqual(ack(secret, id), data);
   }

   private static String mac(String secret, String body) {
      try {
         Mac mac = Mac.getInstance("HmacSHA256");
         mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
         return Base64.getEncoder().encodeToString(mac.doFinal(("superlogin:" + body).getBytes(StandardCharsets.UTF_8)));
      } catch (GeneralSecurityException var3) {
         throw new IllegalStateException(var3);
      }
   }
}
