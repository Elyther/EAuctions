package com.elyther.eauctions;

public enum SortType {
    NEWEST,
    OLDEST,
    CHEAPEST,
    MOST_EXPENSIVE;

    public SortType next() {
        SortType[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public String displayName() {
        return switch (this) {
            case NEWEST -> "Ən yenilər";
            case OLDEST -> "Ən köhnələr";
            case CHEAPEST -> "Ən ucuz";
            case MOST_EXPENSIVE -> "Ən bahalı";
        };
    }
}
