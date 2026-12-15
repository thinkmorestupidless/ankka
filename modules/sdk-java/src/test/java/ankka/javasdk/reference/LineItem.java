package ankka.javasdk.reference;

import ankka.javasdk.annotations.Describe;
import ankka.javasdk.codec.Manifest;

/** One line of a cart, field for field the Scala reference's. */
@Manifest("line-item")
public record LineItem(
    @Describe("The product's id") String productId,
    @Describe("The product's name") String name,
    @Describe("How many; greater than zero") int quantity) {}
