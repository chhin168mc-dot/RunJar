package dev.dynastudio.superlogin;

import org.bukkit.command.CommandExecutor;
import org.bukkit.event.Listener;

interface Entry04 extends Listener, CommandExecutor {
   void onEnable();

   void onDisable();
}
