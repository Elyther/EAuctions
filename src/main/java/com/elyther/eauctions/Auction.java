package com.elyther.eauctions;

import org.bukkit.inventory.ItemStack;
import java.util.UUID;

public record Auction(int id, UUID seller, String sellerName, ItemStack item, double price, long createdAt) {
    public Auction {
        item = item.clone();
    }

    @Override
    public ItemStack item() {
        return item.clone();
    }
}
