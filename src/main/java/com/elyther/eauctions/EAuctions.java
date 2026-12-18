package com.elyther.eauctions;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.io.IOException;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.stream.Collectors;
public final class EAuctions extends JavaPlugin
        implements Listener, TabCompleter {
    private Economy economy;
    private AuctionManager auctionManager;
    private File favoritesFile;
    private YamlConfiguration favoritesYaml;
    private final Map<UUID, ViewState> views = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> confirmationEnabled =
            new ConcurrentHashMap<>();
    private final Set<Integer> buyingAuctions =
            ConcurrentHashMap.newKeySet();
    private enum Category {
        ALL("Tümü"),
        BLOCKS("Bloklar"),
        ORES("Madenler"),
        TOOLS("Aletler"),
        WEAPONS("Silahlar"),
        ARMOR("Zırhlar"),
        FOOD("Yiyecekler"),
        REDSTONE("Redstone"),
        FARMING("Tarım"),
        DECORATION("Dekorasyon"),
        OTHER("Diğer");
        private final String displayName;
        Category(String displayName) {
            this.displayName = displayName;
        }
        String displayName() {
            return displayName;
        }
        Category next() {
            Category[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }
    private static final class ViewState {
        String query = "";
        Category category = Category.ALL;
        SortType sort = SortType.NEWEST;
        int page = 0;
        boolean mine = false;
        boolean favorites = false;
    }
    private static final class AuctionHolder implements InventoryHolder {
        private Inventory inventory;
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!setupEconomy()) {
            getLogger().severe(
                    "Vault ekonomi sağlayıcısı bulunamadı. Plugin kapatılıyor."
            );
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        auctionManager = new AuctionManager(this);
        favoritesFile = new File(
                getDataFolder(),
                "favorites.yml"
        );
        favoritesYaml = YamlConfiguration.loadConfiguration(
                favoritesFile
        );
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("ah") != null) {
            getCommand("ah").setExecutor(this);
            getCommand("ah").setTabCompleter(this);
        } else {
            getLogger().severe(
                    "ah komutu plugin.yml içerisinde bulunamadı!"
            );
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("EAuctions etkinleştirildi.");
    }
    @Override
    public void onDisable() {
        if (auctionManager != null) {
            auctionManager.save();
        }
        saveFavorites();
    }
    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        RegisteredServiceProvider<Economy> registration =
                getServer().getServicesManager()
                        .getRegistration(Economy.class);
        if (registration == null) {
            return false;
        }
        economy = registration.getProvider();
        return economy != null;
    }
    // --------------------------------------------------
    // TAB COMPLETION
    // --------------------------------------------------
    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {
        if (args.length == 1) {
            List<String> suggestions = Arrays.asList(
                    "sell",
                    "search",
                    "reload",
                    "toggle",
                    "<search>"
            );
            String input = args[0].toLowerCase(Locale.ROOT);
            return suggestions.stream()
                    .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(input))
                    .collect(Collectors.toList());
        }
        if (args.length == 2
                && args[0].equalsIgnoreCase("sell")) {
            return Collections.singletonList("<fiyat>");
        }
        return Collections.emptyList();
    }
    // --------------------------------------------------
    // COMMANDS
    // --------------------------------------------------
    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Bu komut yalnızca oyuncular içindir.");
            return true;
        }
        if (args.length == 0) {
            if (!player.hasPermission("eauctions.use")) {
                message(player, "&cBu komutu kullanma iznin yok.");
                return true;
            }
            openListing(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "sell" -> {
                if (!player.hasPermission("eauctions.sell")) {
                    message(player, "&cSatış yapma iznin yok.");
                    return true;
                }
                if (args.length < 2) {
                    message(player, "&eKullanım: /ah sell <fiyat>");
                    return true;
                }
                sellHeldItem(player, args[1]);
            }
            case "reload" -> {
                if (!player.hasPermission("eauctions.reload")) {
                    message(player, "&cBu işlem için iznin yok.");
                    return true;
                }
                reloadConfig();
                message(player, "&aYapılandırma yenilendi.");
            }
            case "toggle" -> {
                if (!player.hasPermission("eauctions.toggle")) {
                    message(player, "&cBu işlem için iznin yok.");
                    return true;
                }
                boolean enabled = confirmationEnabled.getOrDefault(
                        player.getUniqueId(),
                        getConfig().getBoolean(
                                "settings.confirmation-enabled-by-default",
                                true
                        )
                );
                confirmationEnabled.put(
                        player.getUniqueId(),
                        !enabled
                );
                message(
                        player,
                        !enabled
                                ? "&aSatın alma onayı etkinleştirildi."
                                : "&eSatın alma onayı devre dışı bırakıldı."
                );
            }
            case "search" -> openSearchDialog(player);
            default -> {
                ViewState state = views.computeIfAbsent(
                        player.getUniqueId(),
                        ignored -> new ViewState()
                );
                state.query = String.join(" ", args).trim();
                state.page = 0;
                openListing(player);
            }
        }
        return true;
    }
    // --------------------------------------------------
    // SELL
    // --------------------------------------------------
    private void sellHeldItem(Player player, String rawPrice) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            message(player, "&cElinde satılacak bir eşya yok.");
            return;
        }
        double price;
        try {
            price = parsePrice(rawPrice);
        } catch (NumberFormatException exception) {
            message(player, "&cGeçersiz fiyat. Örnek: 1500, 2k, 1.5m");
            return;
        }
        double min = getConfig().getDouble(
                "settings.minimum-price",
                1.0
        );
        double max = getConfig().getDouble(
                "settings.maximum-price",
                1.0E12
        );
        if (!Double.isFinite(price) || price < min || price > max) {
            message(player, "&cFiyat izin verilen aralıkta değil.");
            return;
        }
        int limit = getConfig().getInt(
                "settings.max-active-auctions-per-player",
                10
        );
        if (auctionManager.bySeller(player.getUniqueId()).size() >= limit) {
            message(player, "&cAktif ilan limitine ulaştın: " + limit);
            return;
        }
        ItemStack listed = hand.clone();
        Auction auction = auctionManager.add(
                player.getUniqueId(),
                player.getName(),
                listed,
                price
        );
        if (auction == null) {
            message(player, "&cİlan oluşturulamadı.");
            return;
        }
        player.getInventory().setItemInMainHand(null);
        message(
                player,
                "&aİlan oluşturuldu! &7ID: &f#" + auction.id()
                        + " &7Fiyat: &e" + money(price)
        );
    }
    private double parsePrice(String input) {
        String value = input
                .toLowerCase(Locale.ROOT)
                .replace(",", "")
                .trim();
        double multiplier = 1;
        if (value.endsWith("k")) {
            multiplier = 1_000;
            value = value.substring(0, value.length() - 1);
        } else if (value.endsWith("m")) {
            multiplier = 1_000_000;
            value = value.substring(0, value.length() - 1);
        } else if (value.endsWith("b")) {
            multiplier = 1_000_000_000;
            value = value.substring(0, value.length() - 1);
        } else if (value.endsWith("t")) {
            multiplier = 1_000_000_000_000d;
            value = value.substring(0, value.length() - 1);
        }
        return Double.parseDouble(value) * multiplier;
    }
    // --------------------------------------------------
    // AUCTION GUI
    // --------------------------------------------------
    private void openListing(Player player) {
        ViewState state = views.computeIfAbsent(
                player.getUniqueId(),
                ignored -> new ViewState()
        );
        AuctionHolder holder = new AuctionHolder();
        Inventory inventory = Bukkit.createInventory(
                holder,
                54,
                Component.text("ᴇʟʏᴛʜᴇʀ • ᴀᴜᴄᴛɪᴏɴ ʜᴏᴜsᴇ")
        );
        holder.inventory = inventory;
        List<Auction> filtered = filteredAuctions(player, state);
        int maxPage = Math.max(0, (filtered.size() - 1) / 45);
        state.page = Math.min(state.page, maxPage);
        int start = state.page * 45;
        for (int i = 0; i < 45 && start + i < filtered.size(); i++) {
            Auction auction = filtered.get(start + i);
            inventory.setItem(
                    i,
                    auctionIcon(player, auction)
            );
        }
        inventory.setItem(
                45,
                button(Material.ARROW, "&eÖnceki Sayfa")
        );
        inventory.setItem(
                46,
                button(
                        Material.HOPPER,
                        "&bSıralama: &f" + state.sort.displayName()
                )
        );
        inventory.setItem(
                47,
                button(
                        Material.COMPASS,
                        "&bArama",
                        "&7İlanlarda ara"
                )
        );
        inventory.setItem(
                48,
                button(
                        Material.NETHER_STAR,
                        state.favorites
                                ? "&aFavoriler: Aktif"
                                : "&eFavoriler"
                )
        );
        inventory.setItem(
                49,
                button(
                        Material.PLAYER_HEAD,
                        state.mine
                                ? "&aİlanlarım: Aktif"
                                : "&eİlanlarım"
                )
        );
        inventory.setItem(
                50,
                button(Material.ARROW, "&eSonraki Sayfa")
        );
        inventory.setItem(
                51,
                button(
                        Material.CHEST,
                        "&bKategori: &f" + state.category.displayName()
                )
        );
        inventory.setItem(
                52,
                button(
                        Material.BOOK,
                        "&7İlan Sayısı: &f" + filtered.size(),
                        "&7Sayfa: " + (state.page + 1)
                                + "/" + (maxPage + 1)
                )
        );
        inventory.setItem(
                53,
                button(Material.BARRIER, "&cKapat")
        );
        player.openInventory(inventory);
    }
    private List<Auction> filteredAuctions(
            Player player,
            ViewState state
    ) {
        Set<Integer> favoriteIds = getFavorites(
                player.getUniqueId()
        );
        List<Auction> result = auctionManager.all()
                .stream()
                .filter(a ->
                        !state.mine
                                || a.seller().equals(player.getUniqueId())
                )
                .filter(a ->
                        !state.favorites
                                || favoriteIds.contains(a.id())
                )
                .filter(a ->
                        state.query.isBlank()
                                || a.item().getType().name()
                                .toLowerCase(Locale.ROOT)
                                .contains(state.query.toLowerCase(Locale.ROOT))
                                || a.sellerName()
                                .toLowerCase(Locale.ROOT)
                                .contains(state.query.toLowerCase(Locale.ROOT))
                )
                .filter(a ->
                        matchesCategory(
                                a.item().getType(),
                                state.category
                        )
                )
                .collect(Collectors.toCollection(ArrayList::new));
        Comparator<Auction> comparator = switch (state.sort) {
            case NEWEST ->
                    Comparator.comparingLong(Auction::createdAt).reversed();
            case OLDEST ->
                    Comparator.comparingLong(Auction::createdAt);
            case CHEAPEST ->
                    Comparator.comparingDouble(Auction::price);
            case MOST_EXPENSIVE ->
                    Comparator.comparingDouble(Auction::price).reversed();
        };
        result.sort(comparator);
        return result;
    }
    // --------------------------------------------------
    // CATEGORIES
    // --------------------------------------------------
    private boolean matchesCategory(
            Material material,
            Category category
    ) {
        if (category == Category.ALL) {
            return true;
        }
        String name = material.name();
        return switch (category) {
            case BLOCKS -> material.isBlock();
            case ORES ->
                    name.contains("ORE")
                            || name.contains("RAW_")
                            || name.contains("INGOT")
                            || name.equals("DIAMOND")
                            || name.equals("EMERALD")
                            || name.equals("LAPIS_LAZULI")
                            || name.equals("QUARTZ")
                            || name.equals("AMETHYST_SHARD");
            case TOOLS ->
                    name.endsWith("_PICKAXE")
                            || name.endsWith("_AXE")
                            || name.endsWith("_SHOVEL")
                            || name.endsWith("_HOE")
                            || name.equals("SHEARS")
                            || name.equals("FISHING_ROD")
                            || name.equals("FLINT_AND_STEEL");
            case WEAPONS ->
                    name.endsWith("_SWORD")
                            || name.equals("BOW")
                            || name.equals("CROSSBOW")
                            || name.equals("TRIDENT")
                            || name.equals("MACE")
                            || name.equals("ARROW");
            case ARMOR ->
                    name.endsWith("_HELMET")
                            || name.endsWith("_CHESTPLATE")
                            || name.endsWith("_LEGGINGS")
                            || name.endsWith("_BOOTS")
                            || name.equals("ELYTRA")
                            || name.equals("SHIELD");
            case FOOD -> material.isEdible();
            case REDSTONE ->
                    name.contains("REDSTONE")
                            || name.contains("PISTON")
                            || name.contains("REPEATER")
                            || name.contains("COMPARATOR")
                            || name.contains("OBSERVER")
                            || name.contains("HOPPER")
                            || name.contains("DISPENSER")
                            || name.contains("DROPPER");
            case FARMING ->
                    name.contains("SEEDS")
                            || name.contains("SAPLING")
                            || name.contains("WHEAT")
                            || name.contains("CARROT")
                            || name.contains("POTATO")
                            || name.contains("BEETROOT")
                            || name.contains("HOE")
                            || name.contains("FARMLAND");
            case DECORATION ->
                    material.isBlock()
                            && (
                            name.contains("WOOL")
                                    || name.contains("GLASS")
                                    || name.contains("FLOWER")
                                    || name.contains("CARPET")
                                    || name.contains("BANNER")
                                    || name.contains("POT")
                                    || name.contains("PAINTING")
                    );
            case OTHER ->
                    !matchesCategory(material, Category.BLOCKS)
                            && !matchesCategory(material, Category.ORES)
                            && !matchesCategory(material, Category.TOOLS)
                            && !matchesCategory(material, Category.WEAPONS)
                            && !matchesCategory(material, Category.ARMOR)
                            && !matchesCategory(material, Category.FOOD)
                            && !matchesCategory(material, Category.REDSTONE)
                            && !matchesCategory(material, Category.FARMING)
                            && !matchesCategory(material, Category.DECORATION);
            case ALL -> true;
        };
    }
    // --------------------------------------------------
    // AUCTION ITEMS
    // --------------------------------------------------
    private ItemStack auctionIcon(
            Player viewer,
            Auction auction
    ) {
        ItemStack item = auction.item();
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            List<String> lore = new ArrayList<>();
            lore.add("§8§m--------------------");
            lore.add("§7Satıcı: §f" + auction.sellerName());
            lore.add("§7Fiyat: §a" + money(auction.price()));
            lore.add("§7İlan ID: §f#" + auction.id());
            lore.add(
                    "§7Tarih: §f"
                            + new SimpleDateFormat("dd.MM.yyyy HH:mm")
                            .format(new Date(auction.createdAt()))
            );
            lore.add("§8§m--------------------");
            lore.add("§aSol tık: §fSatın al");
            lore.add("§eSağ tık: §fFavorilere ekle/çıkar");
            if (getFavorites(viewer.getUniqueId()).contains(auction.id())) {
                lore.add("§d★ Favorilerde");
            }
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }
    private ItemStack button(
            Material material,
            String name,
            String... lore
    ) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        meta.setDisplayName(color(name));
        if (lore.length > 0) {
            List<String> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(color(line));
            }
            meta.setLore(lines);
        }
        item.setItemMeta(meta);
        return item;
    }
    // --------------------------------------------------
    // INVENTORY EVENTS
    // --------------------------------------------------
    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (!(event.getView().getTopInventory()
                .getHolder(false) instanceof AuctionHolder)) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() == null
                || event.getClickedInventory()
                != event.getView().getTopInventory()) {
            return;
        }
        int slot = event.getRawSlot();
        ViewState state = views.computeIfAbsent(
                player.getUniqueId(),
                ignored -> new ViewState()
        );
        if (slot >= 0 && slot < 45) {
            List<Auction> filtered = filteredAuctions(player, state);
            int index = state.page * 45 + slot;
            if (index >= filtered.size()) {
                return;
            }
            Auction auction = filtered.get(index);
            if (event.isRightClick()) {
                toggleFavorite(player, auction.id());
                openListing(player);
            } else if (event.isLeftClick()) {
                boolean confirmation = confirmationEnabled.getOrDefault(
                        player.getUniqueId(),
                        getConfig().getBoolean(
                                "settings.confirmation-enabled-by-default",
                                true
                        )
                );
                if (confirmation) {
                    openBuyDialog(player, auction.id());
                } else {
                    buy(player, auction.id());
                }
            }
            return;
        }
        switch (slot) {
            case 45 -> {
                state.page = Math.max(0, state.page - 1);
                openListing(player);
            }
            case 46 -> {
                state.sort = state.sort.next();
                state.page = 0;
                openListing(player);
            }
            case 47 -> openSearchDialog(player);
            case 48 -> {
                state.favorites = !state.favorites;
                state.mine = false;
                state.page = 0;
                openListing(player);
            }
            case 49 -> {
                state.mine = !state.mine;
                state.favorites = false;
                state.page = 0;
                openListing(player);
            }
            case 50 -> {
                state.page++;
                openListing(player);
            }
            case 51 -> {
                state.category = state.category.next();
                state.page = 0;
                openListing(player);
            }
            case 53 -> player.closeInventory();
        }
    }
    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory()
                .getHolder(false) instanceof AuctionHolder) {
            event.setCancelled(true);
        }
    }
    // --------------------------------------------------
    // DIALOG HELPER
    // --------------------------------------------------
    private void showDialogAfterClosing(Player player, Dialog dialog) {
        UUID uuid = player.getUniqueId();
        player.closeInventory();
        Bukkit.getScheduler().runTask(this, () -> {
            Player online = Bukkit.getPlayer(uuid);
            if (online == null || !online.isOnline() || !isEnabled()) {
                return;
            }
            online.showDialog(dialog);
        });
    }
    // --------------------------------------------------
    // SEARCH DIALOG
    // --------------------------------------------------
    private void openSearchDialog(Player player) {
        DialogBase base = DialogBase.builder(
                        Component.text("Müzayede Evi • Arama")
                )
                .inputs(List.of(
                        DialogInput.text(
                                        "query",
                                        Component.text("Eşya veya satıcı adı")
                                )
                                .width(300)
                                .labelVisible(true)
                                .maxLength(64)
                                .build()
                ))
                .body(List.of(
                        DialogBody.plainMessage(
                                Component.text(
                                        "Aramak istediğin eşyanın veya satıcının adını yaz."
                                )
                        )
                ))
                .build();
        ActionButton search = ActionButton.create(
                Component.text("Ara"),
                null,
                150,
                DialogAction.customClick(
                        (view, audience) -> {
                            if (!(audience instanceof Player target)) {
                                return;
                            }
                            String query = view.getText("query");
                            UUID uuid = target.getUniqueId();
                            if (!isEnabled()) {
                                return;
                            }
                            try {
                                Bukkit.getScheduler().runTask(this, () -> {
                                    Player online = Bukkit.getPlayer(uuid);
                                    if (online == null || !online.isOnline()) {
                                        return;
                                    }
                                    ViewState state = views.computeIfAbsent(
                                            uuid,
                                            ignored -> new ViewState()
                                    );
                                    state.query = query == null
                                            ? ""
                                            : query.trim();
                                    state.page = 0;
                                    openListing(online);
                                });
                            } catch (IllegalStateException exception) {
                                getLogger().log(
                                        Level.FINE,
                                        "Arama callback'i kapatma sırasında yok sayıldı.",
                                        exception
                                );
                            }
                        },
                        ClickCallback.Options.builder()
                                .uses(1)
                                .build()
                )
        );
        Dialog dialog = Dialog.create(builder -> builder
                .empty()
                .base(base)
                .type(DialogType.notice(search))
        );
        showDialogAfterClosing(player, dialog);
    }
    // --------------------------------------------------
    // BUY CONFIRMATION DIALOG
    // --------------------------------------------------
    private void openBuyDialog(
            Player player,
            int auctionId
    ) {
        Auction auction = auctionManager.get(auctionId);
        if (auction == null) {
            message(player, "&cBu ilan artık mevcut değil.");
            openListing(player);
            return;
        }
        DialogBase base = DialogBase.builder(
                        Component.text("Satın Alma Onayı")
                )
                .body(List.of(
                        DialogBody.plainMessage(
                                Component.text(
                                        "Eşya: " + auction.item().getType().name()
                                                + "\nSatıcı: " + auction.sellerName()
                                                + "\nFiyat: " + money(auction.price())
                                                + "\nİlan ID: #" + auction.id()
                                                + "\n\nBu eşyayı satın almak istiyor musun?"
                                )
                        )
                ))
                .build();
        ActionButton yes = ActionButton.create(
                Component.text("Satın Al"),
                null,
                150,
                DialogAction.customClick(
                        (view, audience) -> {
                            if (!(audience instanceof Player target)) {
                                return;
                            }
                            UUID uuid = target.getUniqueId();
                            if (!isEnabled()) {
                                return;
                            }
                            try {
                                Bukkit.getScheduler().runTask(this, () -> {
                                    Player online = Bukkit.getPlayer(uuid);
                                    if (online != null && online.isOnline()) {
                                        buy(online, auctionId);
                                    }
                                });
                            } catch (IllegalStateException exception) {
                                getLogger().log(
                                        Level.FINE,
                                        "Satın alma callback'i kapatma sırasında yok sayıldı.",
                                        exception
                                );
                            }
                        },
                        ClickCallback.Options.builder()
                                .uses(1)
                                .build()
                )
        );
        ActionButton no = ActionButton.create(
                Component.text("İptal"),
                null,
                150,
                null
        );
        Dialog dialog = Dialog.create(builder -> builder
                .empty()
                .base(base)
                .type(DialogType.confirmation(yes, no))
        );
        showDialogAfterClosing(player, dialog);
    }
    // --------------------------------------------------
    // PURCHASE
    // --------------------------------------------------
    private void buy(Player buyer, int auctionId) {
        if (!buyingAuctions.add(auctionId)) {
            message(buyer, "&cBu ilan şu anda satın alınıyor.");
            return;
        }
        try {
            Auction current = auctionManager.get(auctionId);
            if (current == null) {
                message(buyer, "&cBu ilan artık satılmış veya silinmiş.");
                return;
            }
            if (current.seller().equals(buyer.getUniqueId())) {
                message(buyer, "&cKendi ilanını satın alamazsın.");
                return;
            }
            if (!economy.has(buyer, current.price())) {
                message(buyer, "&cBakiyen yeterli değil.");
                return;
            }
            ItemStack purchased = current.item();
            if (!hasSpaceFor(buyer, purchased)) {
                message(buyer, "&cEnvanterinde yeterli alan yok.");
                return;
            }
            Auction removed = auctionManager.removeAndReturn(auctionId);
            if (removed == null) {
                message(buyer, "&cBu ilan zaten satın alınmış.");
                return;
            }
            var withdraw = economy.withdrawPlayer(
                    buyer,
                    removed.price()
            );
            if (!withdraw.transactionSuccess()) {
                auctionManager.restore(removed);
                message(
                        buyer,
                        "&cÖdeme alınamadı. İlan geri yüklendi."
                );
                return;
            }
            OfflinePlayer seller = Bukkit.getOfflinePlayer(
                    removed.seller()
            );
            var deposit = economy.depositPlayer(
                    seller,
                    removed.price()
            );
            if (!deposit.transactionSuccess()) {
                var refund = economy.depositPlayer(
                        buyer,
                        removed.price()
                );
                auctionManager.restore(removed);
                if (!refund.transactionSuccess()) {
                    getLogger().severe(
                            "KRİTİK: Alıcıya para iadesi başarısız oldu. İlan #"
                                    + auctionId
                    );
                }
                message(
                        buyer,
                        "&cSatıcıya ödeme yapılamadı. İlan geri yüklendi."
                );
                return;
            }
            Map<Integer, ItemStack> leftovers =
                    buyer.getInventory().addItem(purchased);
            if (!leftovers.isEmpty()) {
                for (ItemStack leftover : leftovers.values()) {
                    buyer.getWorld().dropItemNaturally(
                            buyer.getLocation(),
                            leftover
                    );
                }
                message(
                        buyer,
                        "&eBazı eşyalar envantere sığmadığı için yere bırakıldı."
                );
            }
            message(
                    buyer,
                    "&aSatın alındı: &f"
                            + purchased.getType().name()
                            + " &a— &e"
                            + money(removed.price())
            );
            Player onlineSeller = Bukkit.getPlayer(
                    removed.seller()
            );
            if (onlineSeller != null) {
                message(
                        onlineSeller,
                        "&aİlanın satıldı! &e+"
                                + money(removed.price())
                );
            }
            openListing(buyer);
        } finally {
            buyingAuctions.remove(auctionId);
        }
    }
    // --------------------------------------------------
    // INVENTORY SPACE
    // --------------------------------------------------
    private boolean hasSpaceFor(
            Player player,
            ItemStack item
    ) {
        Inventory simulated = Bukkit.createInventory(
                null,
                36
        );
        ItemStack[] contents = new ItemStack[36];
        for (int i = 0; i < 36; i++) {
            ItemStack existing = player.getInventory().getItem(i);
            contents[i] = existing == null
                    ? null
                    : existing.clone();
        }
        simulated.setContents(contents);
        return simulated.addItem(item.clone()).isEmpty();
    }
    // --------------------------------------------------
    // FAVORITES
    // --------------------------------------------------
    private void toggleFavorite(
            Player player,
            int auctionId
    ) {
        Set<Integer> favorites = getFavorites(
                player.getUniqueId()
        );
        if (favorites.remove(auctionId)) {
            message(player, "&eİlan favorilerden kaldırıldı.");
        } else {
            favorites.add(auctionId);
            message(player, "&aİlan favorilere eklendi.");
        }
        favoritesYaml.set(
                "favorites." + player.getUniqueId(),
                favorites.stream().sorted().toList()
        );
        saveFavorites();
    }
    private Set<Integer> getFavorites(UUID uuid) {
        List<Integer> ids = favoritesYaml.getIntegerList(
                "favorites." + uuid
        );
        return new HashSet<>(ids);
    }
    private void saveFavorites() {
        if (favoritesYaml == null || favoritesFile == null) {
            return;
        }
        try {
            File parent = favoritesFile.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            favoritesYaml.save(favoritesFile);
        } catch (IOException exception) {
            getLogger().severe(
                    "favorites.yml kaydedilemedi: "
                            + exception.getMessage()
            );
        }
    }
    // --------------------------------------------------
    // UTILITIES
    // --------------------------------------------------
    private String money(double amount) {
        return new DecimalFormat("#,##0.##").format(amount);
    }
    private String color(String text) {
        return text.replace('&', '§');
    }
    private void message(Player player, String text) {
        String prefix = getConfig().getString(
                "messages.prefix",
                "&8[&bEAuctions&8] "
        );
        player.sendMessage(color(prefix + text));
    }
}
