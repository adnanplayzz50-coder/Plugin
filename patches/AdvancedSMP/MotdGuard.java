package dev.example.advanceditems;

import net.kyori.adventure.text.Component;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.server.ServerListPingEvent;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Enforces the saved MOTD in server-list ping responses. */
public final class MotdGuard implements Listener, CommandExecutor {
    private static final Pattern AMPERSAND_HEX = Pattern.compile("(?i)&x(?:&[0-9a-f]){6}");
    private static final Pattern HEX_SHORTHAND = Pattern.compile("(?i)&#([0-9a-f]{6})");

    private final AdvancedItemsPlugin plugin;

    public MotdGuard(AdvancedItemsPlugin plugin) {
        this.plugin = plugin;
    }

    private String protectedMotd() {
        return plugin.getConfig().getString("motd.protected", "&6Advanced SMP &8| &bWelcome!");
    }

    private void save(String value) {
        plugin.getConfig().set("motd.protected", value);
        plugin.saveConfig();
    }

    /** Converts legacy ampersand codes and full hex formats to section codes. */
    private String formatMotd(String input) {
        if (input == null || input.isEmpty()) return "";
        Matcher shorthand = HEX_SHORTHAND.matcher(input);
        StringBuffer expanded = new StringBuffer();
        while (shorthand.find()) {
            String hex = shorthand.group(1).toLowerCase(Locale.ROOT);
            StringBuilder replacement = new StringBuilder("§x");
            for (char digit : hex.toCharArray()) replacement.append('§').append(digit);
            shorthand.appendReplacement(expanded, Matcher.quoteReplacement(replacement.toString()));
        }
        shorthand.appendTail(expanded);

        Matcher ampHex = AMPERSAND_HEX.matcher(expanded.toString());
        StringBuffer convertedHex = new StringBuffer();
        while (ampHex.find()) {
            ampHex.appendReplacement(convertedHex, Matcher.quoteReplacement(ampHex.group().replace('&', '§')));
        }
        ampHex.appendTail(convertedHex);

        // Existing §x§R§R§G§G§B§B sequences pass through unchanged.
        return ChatColor.translateAlternateColorCodes('&', convertedHex.toString());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPing(ServerListPingEvent event) {
        String formatted = formatMotd(protectedMotd());
        if (!event.getMotd().equals(formatted)) {
            plugin.logs().record("MOTD", "SYSTEM", "Applied protected MOTD to server-list ping.");
            event.setMotd(formatted);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("Only operators can manage the MOTD."));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("Protected MOTD: " + protectedMotd()));
            sender.sendMessage(Component.text("Use /motd set <text> or /motd reset"));
            sender.sendMessage(Component.text("Supports & legacy codes, § codes, &x hex, and &#RRGGBB."));
            return true;
        }
        if (args[0].equalsIgnoreCase("set") && args.length > 1) {
            String value = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
            save(value);
            plugin.logs().record("MOTD", sender.getName(), "Changed protected MOTD to: " + value);
            sender.sendMessage(Component.text("Protected MOTD updated. Colour codes will be applied on server-list pings."));
            return true;
        }
        if (args[0].equalsIgnoreCase("reset")) {
            String value = "&6Advanced SMP &8| &bWelcome!";
            save(value);
            plugin.logs().record("MOTD", sender.getName(), "Reset protected MOTD");
            sender.sendMessage(Component.text("Protected MOTD reset."));
            return true;
        }
        sender.sendMessage(Component.text("Usage: /motd [set <text>|reset]"));
        return true;
    }
}
