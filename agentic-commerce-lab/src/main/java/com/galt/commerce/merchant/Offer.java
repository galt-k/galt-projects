package com.galt.commerce.merchant;

import java.util.List;

public record Offer(String merchant, String sku, int cents) {
    public static final List<Offer> CATALOG = List.of(
            new Offer("A", "WH-1000XM5", 24900),
            new Offer("B", "WH-1000XM5", 25900));
}
