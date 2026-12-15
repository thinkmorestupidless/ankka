package ankka.javasdk.cart;

import ankka.javasdk.codec.Manifest;

@Manifest("line-item")
public record LineItem(String productId, String name, int quantity) {}
