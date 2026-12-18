package com.elyther.eauctions;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogBase;
import io.papermc.paper.dialog.DialogInput;
import io.papermc.paper.dialog.DialogType;
import io.papermc.paper.dialog.body.DialogBody;
import io.papermc.paper.dialog.action.DialogAction;
import io.papermc.paper.dialog.button.ActionButton;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

public final class EAuctions extends JavaPlugin implements Listener {
    private Economy economy;
    private AuctionManager auctions;
    private File favoritesFile;
    private YamlConfiguration favorites;
    private final Map<UUID, String> searches = new HashMap<>();
    private final Map<UUID, Integer> pages = new HashMap<>();
    private final Map<UUID, SortType> sorts = new HashMap<>();
    private final Set<UUID> viewingMine = new HashSet<>();
    private final Set<UUID> favoriteMode = new HashSet<>();
    private final Map<UUID, Integer> pendingBuy = new HashMap<>();
    private final Set<UUID> confirmationOff = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResourceIfMissing("lang.yml");
        if (!hookEconomy()) {
            getLogger().severe("Vault veya ekonomi sağlayıcısı bulunamadı; EAuctions kapatılıyor.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getDataFolder().mkdirs();
        auctions = new AuctionManager(this);
        favoritesFile = new File(getDataFolder(), "favorites.yml");
        favorites = YamlConfiguration.loadConfiguration(favoritesFile);
        Bukkit.getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("ah")).setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Bu komut yalnızca oyuncular içindir.");
                return true;
            }
            if (!player.hasPermission("eauctions.use")) {
                msg(player, "messages.no-permission");
                return true;
            }
            if (args.length == 0) {
                openAuctions(player);
            } else if (args[0].equalsIgnoreCase("sell")) {
                sell(player, args);
            } else if (args[0].equalsIgnoreCase("reload")) {
                if (!player.hasPermission("eauctions.reload")) {
                    msg(player, "messages.no-permission");
                    return true;
                }
                reloadConfig();
                msg(player, "messages.reload");
            } else if (args[0].equalsIgnoreCase("toggle")) {
                if (confirmationOff.add(player.getUniqueId())) {
                    msg(player, "messages.purchase-disabled");
                } else {
                    confirmationOff.remove(player.getUniqueId());
                    player.sendMessage(prefix() + "§aSatın alma onayı açıldı.");
                }
            } else {
                openSearchDialog(player, String.join(" ", args));
            }
            return true;
        });
        getLogger().info("EAuctions 2.0 etkinleştirildi.");
    }

    @Override
    public void onDisable() {
        if (auctions != null) auctions.save();
        saveFavorites();
    }

    private boolean hookEconomy() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    private void saveResourceIfMissing(String name) {
        File f = new File(getDataFolder(), name);
        if (!f.exists()) saveResource(name, false);
    }

    private String raw(String path) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(), "lang.yml")).getString(path, path);
    }

    private String color(String text) {
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', text);
    }

    private String prefix() { return color(raw("prefix")); }
    private void msg(Player p, String path) { p.sendMessage(prefix() + color(raw(path))); }

    private void sell(Player p, String[] args) {
        if (!p.hasPermission("eauctions.sell")) { msg(p, "messages.no-permission"); return; }
        if (args.length < 2) { p.sendMessage(prefix() + "§cKullanım: /ah sell <fiyat>"); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) { msg(p, "messages.invalid-item"); return; }
        double price;
        try { price = Double.parseDouble(args[1].replace(",", "")); }
        catch (NumberFormatException ex) { msg(p, "messages.invalid-price"); return; }
        double min = getConfig().getDouble("auction.min-price", 1);
        double max = getConfig().getDouble("auction.max-price", 1.0E12);
        if (!Double.isFinite(price) || price < min || price > max) { msg(p, "messages.invalid-price"); return; }
        int limit = getConfig().getInt("auction.max-active-per-player", 5);
        if (auctions.bySeller(p.getUniqueId()).size() >= limit) {
            p.sendMessage(prefix() + "§cAktif ilan sınırına ulaştın (" + limit + ").");
            return;
        }
        ItemStack listed = hand.clone();
        auctions.add(p.getUniqueId(), p.getName(), listed, price);
        p.getInventory().setItemInMainHand(null);
        p.sendMessage(prefix() + color(raw("messages.sold").replace("%price%", money(price))));
    }

    private String money(double amount) {
        return getConfig().getString("auction.currency-symbol", "$") + String.format(Locale.US, "%.2f", amount);
    }

    private void openAuctions(Player p) {
        viewingMine.remove(p.getUniqueId());
        favoriteMode.remove(p.getUniqueId());
        searches.putIfAbsent(p.getUniqueId(), "");
        pages.put(p.getUniqueId(), 0);
        openListing(p, false);
    }

    private void openListing(Player p, boolean favoriteView) {
        String title = color(raw(favoriteView ? "gui.favorites-title" : "gui.title"));
        Inventory inv = Bukkit.createInventory(null, 54, Component.text(org.bukkit.ChatColor.stripColor(title)));
        List<Auction> list;
        if (favoriteView) {
            list = favoriteMatches(p);
        } else {
            list = viewingMine.contains(p.getUniqueId())
                    ? auctions.bySeller(p.getUniqueId())
                    : auctions.all().stream().filter(a -> matches(a, searches.getOrDefault(p.getUniqueId(), ""))).collect(Collectors.toCollection(ArrayList::new));
        }
        SortType sort = sorts.getOrDefault(p.getUniqueId(), SortType.NEWEST);
        Comparator<Auction> comparator = switch (sort) {
            case NEWEST -> Comparator.comparingLong(Auction::createdAt).reversed();
            case OLDEST -> Comparator.comparingLong(Auction::createdAt);
            case CHEAPEST -> Comparator.comparingDouble(Auction::price);
            case MOST_EXPENSIVE -> Comparator.comparingDouble(Auction::price).reversed();
        };
        list.sort(comparator);
        int page = pages.getOrDefault(p.getUniqueId(), 0);
        int start = page * 45;
        for (int i = 0; i < 45 && start + i < list.size(); i++) {
            Auction a = list.get(start + i);
            ItemStack display = a.item();
            ItemMeta meta = display.getItemMeta();
            List<String> lore = new ArrayList<>();
            lore.add("§7Satıcı: §f" + a.sellerName());
            lore.add("§7Fiyat: §a" + money(a.price()));
            lore.add("§8İlan #" + a.id());
            lore.add("§eSol tık: Satın al");
            lore.add("§dSağ tık: Favoriye ekle / çıkar");
            if (meta != null) { meta.setLore(lore); display.setItemMeta(meta); }
            inv.setItem(i, display);
        }
        inv.setItem(45, button(Material.ARROW, color(raw("gui.previous"))));
        inv.setItem(46, button(Material.COMPASS, color(raw("gui.search")) + " §7(Arama penceresi)"));
        inv.setItem(47, button(Material.NETHER_STAR, color(raw("gui.favorites"))));
        inv.setItem(48, button(Material.BOOK, color(raw("gui.my-auctions"))));
        inv.setItem(49, button(Material.HOPPER, color(raw("gui.sort")) + " §7(" + sort.name() + ")"));
        inv.setItem(50, button(Material.SUNFLOWER, color(raw("gui.refresh"))));
        inv.setItem(53, button(Material.ARROW, color(raw("gui.next"))));
        p.openInventory(inv);
    }

    private ItemStack button(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name));
        item.setItemMeta(meta);
        return item;
    }

    private boolean matches(Auction a, String query) {
        if (query == null || query.isBlank()) return true;
        String q = query.toLowerCase(Locale.ROOT);
        String material = a.item().getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        String display = a.item().hasItemMeta() && a.item().getItemMeta().hasDisplayName()
                ? org.bukkit.ChatColor.stripColor(a.item().getItemMeta().getDisplayName()).toLowerCase(Locale.ROOT) : "";
        return material.contains(q) || display.contains(q);
    }

    private List<Auction> favoriteMatches(Player p) {
        List<String> favs = favorites.getStringList("players." + p.getUniqueId());
        String query = searches.getOrDefault(p.getUniqueId(), "");
        return auctions.all().stream().filter(a -> favs.contains(a.item().getType().name()) && matches(a, query)).toList();
    }

    private void openSearchDialog(Player p, String initial, boolean inFavorites) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("EAuctions - Arama"))
                        .inputs(List.of(DialogInput.text("query", Component.text("Eşya adı veya anahtar kelime"))
                                .initial(initial == null ? "" : initial).maxLength(80).build()))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.create(Component.text("Ara"), null, 120,
                                DialogAction.customClick((view, audience) -> {
                                    if (!(audience instanceof Player player)) return;
                                    String query = view.getText("query");
                                    searches.put(player.getUniqueId(), query == null ? "" : query.trim());
                                    pages.put(player.getUniqueId(), 0);
                                    viewingMine.remove(player.getUniqueId());
                                    if (inFavorites) favoriteMode.add(player.getUniqueId());
                                    else favoriteMode.remove(player.getUniqueId());
                                    openListing(player, inFavorites);
                                }, io.papermc.paper.dialog.action.ClickCallback.Options.builder().uses(1).build())),
                        ActionButton.create(Component.text("İptal"), null, 120,
                                DialogAction.customClick((view, audience) -> {
                                    if (audience instanceof Player player) openListing(player, inFavorites);
                                }, io.papermc.paper.dialog.action.ClickCallback.Options.builder().uses(1).build()))
                )));
        p.showDialog(dialog);
    }

    private void openBuyDialog(Player p, Auction auction) {
        if (!getConfig().getBoolean("purchase-confirmation", true) || confirmationOff.contains(p.getUniqueId())) {
            purchase(p, auction.id());
            return;
        }
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Satın Alma Onayı"))
                        .body(List.of(DialogBody.plainMessage(Component.text(
                                "Eşya: " + auction.item().getType().name() +
                                "\\nSatıcı: " + auction.sellerName() +
                                "\\nFiyat: " + money(auction.price())))))
                        .canCloseWithEscape(true).build())
                .type(DialogType.confirmation(
                        ActionButton.create(Component.text("Satın Al"), null, 120,
                                DialogAction.customClick((view, audience) -> {
                                    if (audience instanceof Player player) purchase(player, auction.id());
                                }, io.papermc.paper.dialog.action.ClickCallback.Options.builder().uses(1).build())),
                        ActionButton.create(Component.text("Vazgeç"), null, 120,
                                DialogAction.customClick((view, audience) -> {
                                    if (audience instanceof Player player) openListing(player, inFavorites);
                                }, io.papermc.paper.dialog.action.ClickCallback.Options.builder().uses(1).build()))
                )));
        p.showDialog(dialog);
    }

    private void purchase(Player buyer, int id) {
        Auction a = auctions.get(id);
        if (a == null) { buyer.sendMessage(prefix() + "§cBu ilan artık mevcut değil."); openListing(buyer, false); return; }
        if (a.seller().equals(buyer.getUniqueId())) { msg(buyer, "messages.own-item"); return; }
        if (economy.getBalance(buyer) < a.price()) { msg(buyer, "messages.no-money"); return; }
        if (buyer.getInventory().firstEmpty() == -1) { msg(buyer, "messages.inventory-full"); return; }
        if (!auctions.remove(id)) return;
        var withdraw = economy.withdrawPlayer(buyer, a.price());
        if (!withdraw.transactionSuccess()) {
            auctions.add(a.seller(), a.sellerName(), a.item(), a.price());
            msg(buyer, "messages.no-money");
            return;
        }
        var deposit = economy.depositPlayer(Bukkit.getOfflinePlayer(a.seller()), a.price());
        if (!deposit.transactionSuccess()) {
            economy.depositPlayer(buyer, a.price());
            auctions.add(a.seller(), a.sellerName(), a.item(), a.price());
            buyer.sendMessage(prefix() + "§cSatıcıya ödeme yapılamadı; işlem geri alındı.");
            return;
        }
        buyer.getInventory().addItem(a.item());
        buyer.sendMessage(prefix() + color(raw("messages.bought")
                .replace("%item%", a.item().getType().name())
                .replace("%price%", money(a.price()))));
        buyer.closeInventory();
    }

    private void saveFavorites() {
        if (favorites == null || favoritesFile == null) return;
        try { favorites.save(favoritesFile); }
        catch (IOException ex) { getLogger().severe("Could not save favorites.yml: " + ex.getMessage()); }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        String title = org.bukkit.ChatColor.stripColor(event.getView().getTitle());
        if (!title.equals(org.bukkit.ChatColor.stripColor(color(raw("gui.title"))))
                && !title.equals(org.bukkit.ChatColor.stripColor(color(raw("gui.favorites-title"))))) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (slot < 0) return;
        boolean favView = title.equals(org.bukkit.ChatColor.stripColor(color(raw("gui.favorites-title"))));
        if (slot < 45) {
            List<Auction> list = favView ? favoriteMatches(p) :
                    (viewingMine.contains(p.getUniqueId()) ? auctions.bySeller(p.getUniqueId()) :
                            auctions.all().stream().filter(a -> matches(a, searches.getOrDefault(p.getUniqueId(), ""))).collect(Collectors.toCollection(ArrayList::new)));
            list = new ArrayList<>(list);
            SortType sort = sorts.getOrDefault(p.getUniqueId(), SortType.NEWEST);
            Comparator<Auction> cmp = switch (sort) {
                case NEWEST -> Comparator.comparingLong(Auction::createdAt).reversed();
                case OLDEST -> Comparator.comparingLong(Auction::createdAt);
                case CHEAPEST -> Comparator.comparingDouble(Auction::price);
                case MOST_EXPENSIVE -> Comparator.comparingDouble(Auction::price).reversed();
            };
            list.sort(cmp);
            int index = pages.getOrDefault(p.getUniqueId(), 0) * 45 + slot;
            if (index < list.size()) {
                Auction selected = list.get(index);
                if (event.isRightClick()) {
                    String path = "players." + p.getUniqueId();
                    List<String> favs = new ArrayList<>(favorites.getStringList(path));
                    String material = selected.item().getType().name();
                    if (favView) {
                        favs.removeIf(material::equals);
                        p.sendMessage(prefix() + color(raw("messages.favorite-removed")));
                    } else {
                        if (!favs.contains(material)) favs.add(material);
                        p.sendMessage(prefix() + color(raw("messages.favorite-added")));
                    }
                    favorites.set(path, favs);
                    saveFavorites();
                    openListing(p, favView);
                } else {
                    openBuyDialog(p, selected);
                }
            }
            return;
        }
        switch (slot) {
            case 45 -> pages.put(p.getUniqueId(), Math.max(0, pages.getOrDefault(p.getUniqueId(), 0) - 1));
            case 46 -> { openSearchDialog(p, searches.getOrDefault(p.getUniqueId(), ""), favView); return; }
            case 47 -> { pages.put(p.getUniqueId(), 0); if (favView) favoriteMode.remove(p.getUniqueId()); else favoriteMode.add(p.getUniqueId()); openListing(p, !favView); return; }
            case 48 -> { favoriteMode.remove(p.getUniqueId()); viewingMine.add(p.getUniqueId()); pages.put(p.getUniqueId(), 0); openListing(p, false); return; }
            case 49 -> {
                SortType[] values = SortType.values();
                SortType current = sorts.getOrDefault(p.getUniqueId(), SortType.NEWEST);
                sorts.put(p.getUniqueId(), values[(current.ordinal() + 1) % values.length]);
            }
            case 50 -> { }
            case 53 -> pages.put(p.getUniqueId(), pages.getOrDefault(p.getUniqueId(), 0) + 1);
        }
        openListing(p, favView);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        String title = org.bukkit.ChatColor.stripColor(event.getView().getTitle());
        if (title.equals(org.bukkit.ChatColor.stripColor(color(raw("gui.title"))))
                || title.equals(org.bukkit.ChatColor.stripColor(color(raw("gui.favorites-title"))))) event.setCancelled(true);
    }

    @EventHandler
    public void onFavoriteClick(InventoryClickEvent event) {
        // Kept as a separate event method for readability; the main click handler owns all auction GUI actions.
    }
}
