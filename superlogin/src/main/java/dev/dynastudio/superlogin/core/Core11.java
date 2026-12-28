package dev.dynastudio.superlogin.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Core11 {
   private static final Pattern GRADIENT = Pattern.compile("<gradient:([^>]+)>(.*?)</gradient>");
   private static final Pattern TAG = Pattern.compile("<(/?)(#[0-9A-Fa-f]{6}|white|gray|dark_gray|bold)>");

   private Core11() {
   }

   public static String render(String text) {
      Matcher g = GRADIENT.matcher(text);
      StringBuilder out = new StringBuilder();

      while (g.find()) {
         g.appendReplacement(out, Matcher.quoteReplacement(gradient(g.group(1), g.group(2))));
      }

      g.appendTail(out);
      Matcher t = TAG.matcher(out);
      StringBuilder done = new StringBuilder();

      while (t.find()) {
         String tag = t.group(2);
         String code = !t.group(1).isEmpty()
            ? "§r"
            : (
               tag.startsWith("#")
                  ? hex(Integer.parseInt(tag.substring(1), 16))
                  : (tag.equals("white") ? "§f" : (tag.equals("gray") ? "§7" : (tag.equals("dark_gray") ? "§8" : "§l")))
            );
         t.appendReplacement(done, code);
      }

      t.appendTail(done);
      return done.toString();
   }

   public static String animated(String template, int step) {
      return render(template.replace("{phase}", String.format(Locale.ROOT, "%.1f", (double)(step % 20) / 10.0 - 1.0)));
   }

   public static String countdown(String template, int left, int total) {
      int filled = Math.max(0, Math.min(10, (int)Math.ceil((double)left * 10.0 / (double)Math.max(1, total))));
      String color = left * 2 > total ? "#69F0AE" : (left * 5 > total ? "#FFD54F" : "#FF5252");
      String bar = "<" + color + ">" + "■".repeat(filled) + "</" + color + "><dark_gray>" + "■".repeat(10 - filled) + "</dark_gray>";
      return render(template.replace("{bar}", bar).replace("{color}", color).replace("{seconds}", Integer.toString(left)));
   }

   private static String gradient(String spec, String body) {
      String[] parts = spec.split(":");
      int count = 0;
      double phase = 0.0;
      int[] colors = new int[parts.length];

      for (String part : parts) {
         if (part.startsWith("#")) {
            colors[count++] = Integer.parseInt(part.substring(1), 16);
         } else if (!part.startsWith("{")) {
            phase = Double.parseDouble(part);
         }
      }

      if (count == 0) {
         return body;
      } else {
         boolean bold = body.contains("<bold>");
         String plain = body.replace("<bold>", "").replace("</bold>", "");
         StringBuilder out = new StringBuilder();

         for (int i = 0; i < plain.length(); i++) {
            double at = plain.length() < 2 ? 0.0 : (double)i / (double)(plain.length() - 1);
            if (phase != 0.0) {
               at = Math.abs((at + phase) % 2.0);
               if (at > 1.0) {
                  at = 2.0 - at;
               }
            }

            double position = at * (double)(count - 1);
            int first = Math.min((int)position, Math.max(0, count - 2));
            int second = Math.min(first + 1, count - 1);
            out.append(hex(mix(colors[first], colors[second], position - (double)first)));
            if (bold) {
               out.append("§l");
            }

            out.append(plain.charAt(i));
         }

         return out.append("§r").toString();
      }
   }

   private static int mix(int a, int b, double t) {
      int result = 0;

      for (int shift = 16; shift >= 0; shift -= 8) {
         int x = a >> shift & 0xFF;
         int y = b >> shift & 0xFF;
         result |= (int)Math.round((double)x + (double)(y - x) * t) << shift;
      }

      return result;
   }

   private static String hex(int rgb) {
      StringBuilder out = new StringBuilder("§x");

      for (char c : String.format(Locale.ROOT, "%06x", rgb).toCharArray()) {
         out.append('§').append(c);
      }

      return out.toString();
   }
}
