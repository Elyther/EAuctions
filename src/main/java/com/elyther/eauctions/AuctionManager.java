package com.elyther.eauctions;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class AuctionManager {
    private final EAuctions plugin;
    private final File file;
    private final List<Auction> auctions = new ArrayList<>();
    private int nextId = 1;

    public AuctionManager(EAuctions plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "auctions.yml");
        load();
    }

    public synchronized Auction add(UUID seller, String sellerName, ItemStack item, double price) {
        Auction auction = new Auction(nextId++, seller, sellerName, item, price, System.currentTimeMillis());
        auctions.add(auction);
        save();
        return auction;
    }

    public synchronized boolean remove(int id) {
        boolean removed = auctions.removeIf(a -> a.id() == id);
        if (removed) save();
        return removed;
    }

    public synchronized Auction get(int id) {
        return auctions.stream().filter(a -> a.id() == id).findFirst().orElse(null);
    }

    public synchronized List<Auction> all() {
        return new ArrayList<>(auctions);
    }

    public synchronized List<Auction> bySeller(UUID uuid) {
        return auctions.stream().filter(a -> a.seller().equals(uuid)).toList();
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("next-id", nextId);
        for (Auction a : auctions) {
            String path = "auctions." + a.id();
            yml.set(path + ".seller", a.seller().toString());
            yml.set(path + ".seller-name", a.sellerName());
            yml.set(path + ".price", a.price());
            yml.set(path + ".created", a.createdAt());
            yml.set(path + ".item", a.item());
        }
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save auctions.yml: " + ex.getMessage());
        }
    }

    private synchronized void load() {
        if (!file.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        nextId = Math.max(1, yml.getInt("next-id", 1));
        ConfigurationSection section = yml.getConfigurationSection("auctions");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            try {
                int id = Integer.parseInt(key);
                UUID seller = UUID.fromString(section.getString(key + ".seller", ""));
                String sellerName = section.getString(key + ".seller-name", "Unknown");
                double price = section.getDouble(key + ".price");
                ItemStack item = section.getItemStack(key + ".item");
                long created = section.getLong(key + ".created", System.currentTimeMillis());
                if (item == null || item.getType().isAir() || price <= 0) continue;
                auctions.add(new Auction(id, seller, sellerName, item, price, created));
                nextId = Math.max(nextId, id + 1);
            } catch (Exception ex) {
                plugin.getLogger().warning("Skipping invalid auction record " + key);
            }
        }
    }
}
