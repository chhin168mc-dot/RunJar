package dev.dynastudio.superlogin.core;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;

public final class Core06 {
   public static Method find(Class<?> connection) throws NoSuchMethodException {
      Method ciphers = null;

      for (Method method : connection.getMethods()) {
         if (!Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class) {
            Class<?>[] types = method.getParameterTypes();
            if (types.length == 1 && types[0] == SecretKey.class) {
               return method;
            }

            if (types.length == 2 && types[0] == Cipher.class && types[1] == Cipher.class) {
               ciphers = method;
            }
         }
      }

      if (ciphers != null) {
         return ciphers;
      } else {
         throw new NoSuchMethodException("No encryption method on " + connection.getName());
      }
   }

   public static void enable(Method method, Object connection, SecretKey key) throws ReflectiveOperationException, GeneralSecurityException {
      if (method.getParameterCount() == 1) {
         method.invoke(connection, key);
      } else {
         method.invoke(connection, cipher(2, key), cipher(1, key));
      }
   }

   private static Cipher cipher(int mode, SecretKey key) throws GeneralSecurityException {
      Cipher cipher = Cipher.getInstance("AES/CFB8/NoPadding");
      cipher.init(mode, key, new IvParameterSpec(key.getEncoded()));
      return cipher;
   }
}
