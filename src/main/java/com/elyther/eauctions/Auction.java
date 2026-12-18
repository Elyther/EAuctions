package com.elyther.eauctions;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

public record Auction(
        int id,
        UUID seller,
        String sellerName,
        ItemStack item,
        double price,
        long createdAt
) {

    public Auction {
        if (id <= 0) {
            throw new IllegalArgumentException("Auction ID must be positive");
        }

        if (seller == null) {
            throw new IllegalArgumentException("Seller cannot be null");
        }

        if (sellerName == null || sellerName.isBlank()) {
            sellerName = "Unknown";
        }

        if (item == null || item.getType().isAir()) {
            throw new IllegalArgumentException("Invalid auction item");
        }

        if (!Double.isFinite(price) || price <= 0) {
            throw new IllegalArgumentException("Invalid auction price");
        }

        item = item.clone();
    }

    @Override
    public ItemStack item() {
        return item.clone();
    }

    public Auction copy() {
        return new Auction(
                id,
                seller,
                sellerName,
                item,
                price,
                createdAt
        );
    }
}
