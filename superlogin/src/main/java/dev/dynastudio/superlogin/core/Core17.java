package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

final class Core17 {
   private Core17() {
   }

   static void adopt(Path dir) throws IOException {
      Path target = dir.toAbsolutePath();
      if (Files.exists(target)) {
         try (Stream<Path> inside = Files.list(target)) {
            if (inside.findAny().isPresent()) {
               return;
            }
         }
      }

      for (String name : new String[]{"AngkorDevLogin", "angkordevlogin"}) {
         Path old = target.resolveSibling(name);
         if (Files.isDirectory(old)) {
            copy(old, target);
            return;
         }
      }
   }

   private static void copy(Path old, Path target) throws IOException {
      Path temp = target.resolveSibling(target.getFileName() + ".copying");

      List<Path> all;
      try (Stream<Path> walk = Files.walk(old)) {
         all = walk.toList();
      }

      for (Path source : all) {
         Path relative = old.relativize(source);
         if (!relative.startsWith("libs")) {
            String name = relative.toString().replace("angkordevlogin.db", "superlogin.db");
            Path copy = temp.resolve(name);
            if (Files.isDirectory(source)) {
               Files.createDirectories(copy);
            } else if (!name.equals("lang.properties") && !name.equals("config.properties")) {
               Files.copy(source, copy, StandardCopyOption.REPLACE_EXISTING);
            } else {
               String text = Files.readString(source, StandardCharsets.UTF_8).replace("AngkorDevLogin", "SuperLogin").replace("/adl", "/bl");
               Files.writeString(copy, text, StandardCharsets.UTF_8);
            }
         }
      }

      Files.deleteIfExists(target);
      Files.move(temp, target);
      System.out.println("[SuperLogin] Copied the data of AngkorDevLogin from " + old);
   }
}
