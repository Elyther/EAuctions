package com.elyther.eauctions;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

public final class AuctionManager {

    private final File file;
    private final List<Auction> auctions = new ArrayList<>();
    private int nextId = 1;

    public AuctionManager(EAuctions plugin) {
        this.file = new File(plugin.getDataFolder(), "auctions.yml");
        load();
    }

    public synchronized Auction add(UUID seller, String sellerName, ItemStack item, double price) {
        Auction auction = new Auction(nextId++, seller, sellerName, item, price, System.currentTimeMillis());
        auctions.add(auction);
        save();
        return auction;
    }

    public synchronized Auction get(int id) {
        return auctions.stream().filter(a -> a.id() == id).findFirst().orElse(null);
    }

    public synchronized boolean remove(int id) {
        boolean removed = auctions.removeIf(a -> a.id() == id);
        if (removed) save();
        return removed;
    }

    /**
     * Removes and returns the exact listing. The returned ID can be restored unchanged.
     */
    public synchronized Auction take(int id) {
        Auction auction = get(id);
        if (auction == null) return null;
        auctions.removeIf(a -> a.id() == id);
        save();
        return auction;
    }

    /**
     * Restores a listing using its original ID. It never allocates a new ID.
     */
    public synchronized boolean restore(Auction auction) {
        if (auction == null || get(auction.id()) != null) return false;
        auctions.add(auction);
        nextId = Math.max(nextId, auction.id() + 1);
        save();
        return true;
    }

    public synchronized List<Auction> all() {
        return new ArrayList<>(auctions);
    }

    public synchronized List<Auction> bySeller(UUID uuid) {
        return auctions.stream()
                .filter(a -> a.seller().equals(uuid))
                .collect(Collectors.toList());
    }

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
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            yaml.save(file);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not save auctions.yml", exception);
        }
    }

    private synchronized void load() {
        auctions.clear();
        if (!file.exists()) return;

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        nextId = Math.max(1, yaml.getInt("next-id", 1));

        ConfigurationSection section = yaml.getConfigurationSection("auctions");
        if (section == null) return;

        for (String key : section.getKeys(false)) {
            try {
                int id = Integer.parseInt(key);
                String sellerText = yaml.getString("auctions." + key + ".seller");
                UUID seller = UUID.fromString(Objects.requireNonNull(sellerText));
                String sellerName = yaml.getString("auctions." + key + ".seller-name", "Unknown");
                double price = yaml.getDouble("auctions." + key + ".price");
                long createdAt = yaml.getLong("auctions." + key + ".created-at", System.currentTimeMillis());
                ItemStack item = yaml.getItemStack("auctions." + key + ".item");

                if (item == null || item.getType().isAir() || !Double.isFinite(price) || price <= 0) {
                    continue;
                }

                auctions.add(new Auction(id, seller, sellerName, item, price, createdAt));
                nextId = Math.max(nextId, id + 1);
            } catch (Exception exception) {
                System.err.println("[EAuctions] Invalid auction entry " + key + ": " + exception.getMessage());
            }
        }
    }
}
