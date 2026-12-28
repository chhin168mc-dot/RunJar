package dev.dynastudio.superlogin.core;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

public final class Core16 {
   private Core16() {
   }

   public static Component render(String text) {
      return (Component)(text.indexOf(167) >= 0 ? LegacyComponentSerializer.legacySection().deserialize(text) : MiniMessage.miniMessage().deserialize(text));
   }

   public static Component animated(String template, int step) {
      double phase = (double)(step % 20) / 10.0 - 1.0;
      return render(template.replace("{phase}", String.format(Locale.ROOT, "%.1f", phase)));
   }

   public static Component countdown(String template, int left, int total) {
      int filled = Math.max(0, Math.min(10, (int)Math.ceil((double)left * 10.0 / (double)Math.max(1, total))));
      String color = left * 2 > total ? "#69F0AE" : (left * 5 > total ? "#FFD54F" : "#FF5252");
      String bar = "<" + color + ">" + "■".repeat(filled) + "</" + color + "><dark_gray>" + "■".repeat(10 - filled) + "</dark_gray>";
      return render(template.replace("{bar}", bar).replace("{color}", color).replace("{seconds}", Integer.toString(left)));
   }
}
