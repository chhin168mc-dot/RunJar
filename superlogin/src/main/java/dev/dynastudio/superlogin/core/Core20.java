package dev.dynastudio.superlogin.core;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;

public final class Core20 {
   private static final int AUTH_FLAG = 766;

   private Core20() {
   }

   public static Core20.Handshake handshake(byte[] packet) {
      ByteBuffer in = ByteBuffer.wrap(packet);
      if (varInt(in) != 0) {
         throw new IllegalArgumentException("not a handshake");
      } else {
         int version = varInt(in);
         bytes(in);
         in.getShort();
         int next = varInt(in);
         return new Core20.Handshake(version, next == 2 || next == 3);
      }
   }

   public static String loginName(byte[] packet) {
      ByteBuffer in = ByteBuffer.wrap(packet);
      if (varInt(in) != 0) {
         return null;
      } else {
         String name = new String(bytes(in), StandardCharsets.UTF_8);
         return !name.isEmpty() && name.length() <= 16 ? name : null;
      }
   }

   public static Core20.KeyResponse keyResponse(byte[] packet) {
      ByteBuffer in = ByteBuffer.wrap(packet);
      if (varInt(in) != 1) {
         throw new IllegalArgumentException("not an encryption response");
      } else {
         return new Core20.KeyResponse(bytes(in), bytes(in));
      }
   }

   public static byte[] encryptionRequest(byte[] publicKey, byte[] token, int version) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      varInt(out, 1);
      bytes(out, new byte[0]);
      bytes(out, publicKey);
      bytes(out, token);
      if (version >= 766) {
         out.write(1);
      }

      return out.toByteArray();
   }

   public static byte[] disconnect(String message) {
      String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      varInt(out, 0);
      bytes(out, ("{\"text\":\"" + escaped + "\"}").getBytes(StandardCharsets.UTF_8));
      return out.toByteArray();
   }

   public static String serverId(SecretKey secret, byte[] publicKey) throws GeneralSecurityException {
      MessageDigest sha = MessageDigest.getInstance("SHA-1");
      sha.update(secret.getEncoded());
      sha.update(publicKey);
      return new BigInteger(sha.digest()).toString(16);
   }

   public static Cipher cipher(int mode, SecretKey key) throws GeneralSecurityException {
      Cipher cipher = Cipher.getInstance("AES/CFB8/NoPadding");
      cipher.init(mode, key, new IvParameterSpec(key.getEncoded()));
      return cipher;
   }

   private static int varInt(ByteBuffer in) {
      int value = 0;

      for (int shift = 0; shift < 35; shift += 7) {
         byte b = in.get();
         value |= (b & 127) << shift;
         if (b >= 0) {
            return value;
         }
      }

      throw new IllegalArgumentException("number too long");
   }

   private static byte[] bytes(ByteBuffer in) {
      int length = varInt(in);
      if (length >= 0 && length <= in.remaining()) {
         byte[] data = new byte[length];
         in.get(data);
         return data;
      } else {
         throw new IllegalArgumentException("bad length");
      }
   }

   private static void varInt(ByteArrayOutputStream out, int value) {
      while ((value & -128) != 0) {
         out.write(value & 127 | 128);
         value >>>= 7;
      }

      out.write(value);
   }

   private static void bytes(ByteArrayOutputStream out, byte[] data) {
      varInt(out, data.length);
      out.write(data, 0, data.length);
   }

   public static record Handshake(int version, boolean login) {
   }

   public static record KeyResponse(byte[] secret, byte[] token) {
   }
}
