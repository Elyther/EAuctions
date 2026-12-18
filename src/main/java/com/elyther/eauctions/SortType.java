package com.elyther.eauctions;

public enum SortType {

    NEWEST("Ən yeni"),
    OLDEST("Ən köhnə"),
    CHEAPEST("Ən ucuz"),
    MOST_EXPENSIVE("Ən bahalı");

    private final String displayName;

    SortType(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public SortType next() {
        SortType[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
