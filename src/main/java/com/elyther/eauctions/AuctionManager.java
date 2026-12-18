package com.elyther.eauctions;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class AuctionManager {

    private final EAuctions plugin;
    private final File file;

    private final List<Auction> auctions = new ArrayList<>();

    private int nextId = 1;

    public AuctionManager(EAuctions plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "auctions.yml");

        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }

        load();
    }

    /**
     * Yeni elan əlavə edir.
     */
    public synchronized Auction add(
            UUID seller,
            String sellerName,
            ItemStack item,
            double price
    ) {
        if (seller == null || item == null || item.getType().isAir()) {
            return null;
        }

        if (!Double.isFinite(price) || price <= 0) {
            return null;
        }

        int id = nextId++;

        Auction auction = new Auction(
                id,
                seller,
                sellerName,
                item,
                price,
                System.currentTimeMillis()
        );

        auctions.add(auction);
        save();

        return auction.copy();
    }

    /**
     * ID əsasında elan tapır.
     */
    public synchronized Auction get(int id) {
        return auctions.stream()
                .filter(a -> a.id() == id)
                .findFirst()
                .map(Auction::copy)
                .orElse(null);
    }

    /**
     * Elanı silir.
     */
    public synchronized boolean remove(int id) {
        Auction auction = findInternal(id);

        if (auction == null) {
            return false;
        }

        auctions.remove(auction);
        save();

        return true;
    }

    /**
     * Elanı silir və əvvəlki məlumatlarını qaytarır.
     * Alış əməliyyatlarında istifadə olunur.
     */
    public synchronized Auction removeAndReturn(int id) {
        Auction auction = findInternal(id);

        if (auction == null) {
            return null;
        }

        auctions.remove(auction);

        Auction removed = auction.copy();

        save();

        return removed;
    }

    /**
     * Silinmiş elanı EYNİ ID ilə bərpa edir.
     */
    public synchronized boolean restore(Auction auction) {
        if (auction == null) {
            return false;
        }

        if (findInternal(auction.id()) != null) {
            return false;
        }

        auctions.add(auction.copy());

        nextId = Math.max(nextId, auction.id() + 1);

        save();

        return true;
    }

    /**
     * Bütün elanları qaytarır.
     */
    public synchronized List<Auction> all() {
        return auctions.stream()
                .sorted(Comparator.comparingLong(Auction::createdAt).reversed())
                .map(Auction::copy)
                .toList();
    }

    /**
     * Satıcının elanlarını qaytarır.
     */
    public synchronized List<Auction> bySeller(UUID seller) {
        if (seller == null) {
            return List.of();
        }

        return auctions.stream()
                .filter(a -> a.seller().equals(seller))
                .map(Auction::copy)
                .toList();
    }

    /**
     * Elan sayını qaytarır.
     */
    public synchronized int size() {
        return auctions.size();
    }

    /**
     * Elan mövcudluğunu yoxlayır.
     */
    public synchronized boolean exists(int id) {
        return findInternal(id) != null;
    }

    /**
     * Daxili elan axtarışı.
     */
    private Auction findInternal(int id) {
        return auctions.stream()
                .filter(a -> a.id() == id)
                .findFirst()
                .orElse(null);
    }

    /**
     * Bütün elanları YAML faylına yazır.
     */
    public synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();

        yaml.set("next-id", nextId);

        for (Auction auction : auctions) {
            String path = "auctions." + auction.id();

            yaml.set(path + ".seller", auction.seller().toString());
            yaml.set(path + ".seller-name", auction.sellerName());
            yaml.set(path + ".price", auction.price());
            yaml.set(path + ".created-at", auction.createdAt());
            yaml.set(path + ".item", auction.item());
        }

        try {
            yaml.save(file);
        } catch (IOException exception) {
            plugin.getLogger().severe(
                    "Auctions could not be saved: " + exception.getMessage()
            );

            exception.printStackTrace();
        }
    }

    /**
     * Elanları YAML faylından yükləyir.
     */
    private synchronized void load() {
        if (!file.exists()) {
            save();
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);

        auctions.clear();

        nextId = Math.max(1, yaml.getInt("next-id", 1));

        ConfigurationSection section =
                yaml.getConfigurationSection("auctions");

        if (section == null) {
            return;
        }

        for (String key : section.getKeys(false)) {
            String path = "auctions." + key;

            try {
                int id = Integer.parseInt(key);

                UUID seller = UUID.fromString(
                        yaml.getString(path + ".seller")
                );

                String sellerName = yaml.getString(
                        path + ".seller-name",
                        "Unknown"
                );

                double price = yaml.getDouble(path + ".price");

                long createdAt = yaml.getLong(
                        path + ".created-at",
                        System.currentTimeMillis()
                );

                ItemStack item = yaml.getItemStack(path + ".item");

                if (id <= 0
                        || item == null
                        || item.getType().isAir()
                        || !Double.isFinite(price)
                        || price <= 0) {
                    continue;
                }

                Auction auction = new Auction(
                        id,
                        seller,
                        sellerName,
                        item,
                        price,
                        createdAt
                );

                auctions.add(auction);

                nextId = Math.max(nextId, id + 1);

            } catch (Exception exception) {
                plugin.getLogger().warning(
                        "Could not load auction ID " + key
                                + ": " + exception.getMessage()
                );
            }
        }

        plugin.getLogger().info(
                "Loaded " + auctions.size() + " auctions."
        );
    }
}
