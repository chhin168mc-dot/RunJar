package dev.dynastudio.superlogin.core;

public record Core04(boolean premium, String name, String hash, String ip, String mojang, String uuid, boolean anyCase) {
   public static Core04 cracked(String name, String hash, String ip) {
      return new Core04(false, name, hash, ip, "", "", false);
   }

   public Core04 withName(String value) {
      return new Core04(this.premium, value, this.hash, this.ip, this.mojang, this.uuid, false);
   }

   public Core04 withHash(String value) {
      return new Core04(this.premium, this.name, value, this.ip, this.mojang, this.uuid, this.anyCase);
   }

   public Core04 withUuid(String value) {
      return new Core04(this.premium, this.name, this.hash, this.ip, this.mojang, value, this.anyCase);
   }
}
