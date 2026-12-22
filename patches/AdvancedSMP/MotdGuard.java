package dev.example.advanceditems;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.AnvilView;

import java.util.List;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Two-line server-list MOTD, edited through an in-game menu and anvil text input. */
public final class MotdGuard implements Listener, CommandExecutor {
    private static final Pattern AMPERSAND_HEX = Pattern.compile("(?i)&x(?:&[0-9a-f]){6}");
    private static final Pattern HEX_SHORTHAND = Pattern.compile("(?i)&#([0-9a-f]{6})");
    private static final String DEFAULT_LINE_1 = "&6&lAdvanced &x&3&d&a&5&f&f&lSMP";
    private static final String DEFAULT_LINE_2 = "&6&lS1 &7&l| &x&3&d&a&5&f&f&l26.4 &8• &fSurvival Multiplayer";
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final AdvancedItemsPlugin plugin;

    private static final class MenuHolder implements InventoryHolder {
        private Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class AnvilHolder implements InventoryHolder {
        private Inventory inventory;
        private final int line;
        private final String initial;
        private AnvilHolder(int line, String initial) { this.line = line; this.initial = initial; }
        @Override public Inventory getInventory() { return inventory; }
    }

    public MotdGuard(AdvancedItemsPlugin plugin) {
        this.plugin = plugin;
        ensureStorageFiles();
        migrateOldSetting();
    }

    /** Create the persistent files on first boot, even before their first data entry. */
    private void ensureStorageFiles() {
        Path data = plugin.getDataFolder().toPath();
        try {
            Files.createDirectories(data.resolve("logs"));
            for (String name : List.of("data.yml", "hearts.yml", "punishments.yml",
                    "levels.yml", "homes.yml", "ranks.yml", "logs/activity.log")) {
                Path file = data.resolve(name);
                if (Files.notExists(file)) Files.createFile(file);
            }
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not initialize AdvancedItems data files: " + ex.getMessage());
        }
    }

    private void migrateOldSetting() {
        if (plugin.getConfig().contains("motd.line1") || plugin.getConfig().contains("motd.line2")) return;
        String old = plugin.getConfig().getString("motd.protected", DEFAULT_LINE_1 + "\\n" + DEFAULT_LINE_2);
        String[] lines = old.split("\\n", 2);
        plugin.getConfig().set("motd.line1", lines.length > 0 ? lines[0] : DEFAULT_LINE_1);
        plugin.getConfig().set("motd.line2", lines.length > 1 ? lines[1] : DEFAULT_LINE_2);
        plugin.saveConfig();
    }

    private String line(int number) {
        return plugin.getConfig().getString(number == 1 ? "motd.line1" : "motd.line2",
                number == 1 ? DEFAULT_LINE_1 : DEFAULT_LINE_2);
    }

    private String protectedMotd() {
        return line(1) + "\\n" + line(2);
    }

    private void saveLine(int number, String value, String actor) {
        plugin.getConfig().set(number == 1 ? "motd.line1" : "motd.line2", value);
        plugin.getConfig().set("motd.protected", number == 1 ? value + "\\n" + line(2) : line(1) + "\\n" + value);
        plugin.saveConfig();
        plugin.logs().record("MOTD", actor, "Updated MOTD line " + number + ": " + value);
    }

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
        return ChatColor.translateAlternateColorCodes('&', convertedHex.toString());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPing(ServerListPingEvent event) {
        String formatted = formatMotd(protectedMotd());
        if (!event.getMotd().equals(formatted)) {
            event.setMotd(formatted);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Run /motd in-game to open the MOTD editor.");
            return true;
        }
        if (!player.isOp() && !player.hasPermission("advitems.motd")) {
            player.sendMessage(Component.text("Only operators can manage the MOTD."));
            return true;
        }
        if (args.length == 0) {
            openMenu(player);
            return true;
        }
        // Keep legacy commands working for console and existing server scripts.
        if (args[0].equalsIgnoreCase("reset")) {
            plugin.getConfig().set("motd.line1", DEFAULT_LINE_1);
            plugin.getConfig().set("motd.line2", DEFAULT_LINE_2);
            plugin.getConfig().set("motd.protected", DEFAULT_LINE_1 + "\\n" + DEFAULT_LINE_2);
            plugin.saveConfig();
            plugin.logs().record("MOTD", player.getName(), "Reset two-line MOTD");
            openMenu(player);
            return true;
        }
        player.sendMessage(Component.text("Use /motd to open the two-line editor."));
        return true;
    }

    private void openMenu(Player player) {
        MenuHolder holder = new MenuHolder();
        Inventory inv = Bukkit.createInventory(holder, 27, Component.text("Advanced SMP | MOTD Editor"));
        holder.inventory = inv;
        inv.setItem(10, item(Material.NAME_TAG, "Edit Line 1", "Click to edit the first server-list line."));
        inv.setItem(16, item(Material.NAME_TAG, "Edit Line 2", "Click to edit the second server-list line."));
        ItemStack preview = item(Material.WRITABLE_BOOK, "Live Preview",
                "Line 1:", line(1), "Line 2:", line(2), "Changes save immediately.");
        ItemMeta meta = preview.getItemMeta();
        meta.lore(List.of(
                Component.text("Line 1:", AdvancedItem.GOLD),
                LEGACY.deserialize(formatMotd(line(1))).decoration(TextDecoration.ITALIC, false),
                Component.text("Line 2:", AdvancedItem.GOLD),
                LEGACY.deserialize(formatMotd(line(2))).decoration(TextDecoration.ITALIC, false),
                Component.text("Saved to config.yml", AdvancedItem.BLUE)
        ));
        preview.setItemMeta(meta);
        inv.setItem(13, preview);
        inv.setItem(22, item(Material.REDSTONE, "Reset to default", "Restore the default two-line MOTD."));
        inv.setItem(26, item(Material.BARRIER, "Close"));
        player.openInventory(inv);
    }

    private void openAnvil(Player player, int lineNumber) {
        String current = line(lineNumber);
        AnvilHolder holder = new AnvilHolder(lineNumber, current);
        Inventory inv = Bukkit.createInventory(holder, InventoryType.ANVIL,
                Component.text("Edit MOTD Line " + lineNumber));
        holder.inventory = inv;
        inv.setItem(0, item(Material.PAPER, current.isEmpty() ? " " : current,
                "Type your new line in the rename field."));
        player.openInventory(inv);
        // Explicitly initialise the anvil rename field; the input item's display name
        // alone does not reliably populate it on every Paper client/version.
        if (player.getOpenInventory() instanceof AnvilView view) {
            view.setRenameText(current);
        }
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!(event.getInventory().getHolder() instanceof AnvilHolder holder)) return;
        String rename = ((AnvilView) event.getView()).getRenameText();
        if (rename == null) rename = holder.initial;
        ItemStack result = new ItemStack(Material.PAPER);
        ItemMeta meta = result.getItemMeta();
        meta.displayName(Component.text("Save Line " + holder.line + ": ").append(
                LEGACY.deserialize(formatMotd(rename))).decoration(TextDecoration.ITALIC, false));
        result.setItemMeta(meta);
        event.setResult(result);
        ((AnvilView) event.getView()).setRepairCost(0);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof MenuHolder) {
            if (event.getClickedInventory() != top) return;
            event.setCancelled(true);
            switch (event.getRawSlot()) {
                case 10 -> openAnvil(player, 1);
                case 16 -> openAnvil(player, 2);
                case 22 -> {
                    plugin.getConfig().set("motd.line1", DEFAULT_LINE_1);
                    plugin.getConfig().set("motd.line2", DEFAULT_LINE_2);
                    plugin.getConfig().set("motd.protected", DEFAULT_LINE_1 + "\\n" + DEFAULT_LINE_2);
                    plugin.saveConfig();
                    plugin.logs().record("MOTD", player.getName(), "Reset two-line MOTD");
                    openMenu(player);
                }
                case 26 -> player.closeInventory();
                default -> { }
            }
            return;
        }
        if (top.getHolder() instanceof AnvilHolder holder) {
            if (event.getClickedInventory() != top) return;
            event.setCancelled(true);
            if (event.getRawSlot() == 2) {
                String value = ((AnvilView) event.getView()).getRenameText();
                if (value == null) value = "";
                if (value.length() > 128) value = value.substring(0, 128);
                saveLine(holder.line, value, player.getName());
                openMenu(player);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder
                || event.getView().getTopInventory().getHolder() instanceof AnvilHolder) {
            event.setCancelled(true);
        }
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name, AdvancedItem.BLUE).decoration(TextDecoration.ITALIC, false));
        if (lore.length > 0) {
            meta.lore(java.util.Arrays.stream(lore).map(s -> Component.text(s, AdvancedItem.GOLD)).toList());
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
