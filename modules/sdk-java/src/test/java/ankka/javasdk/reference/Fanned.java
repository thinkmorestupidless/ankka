package ankka.javasdk.reference;

import ankka.javasdk.codec.Manifest;

/** The n-th message of a change, as every topic component of the reference reads and writes. */
@Manifest("fanned")
public record Fanned(int n) {}
