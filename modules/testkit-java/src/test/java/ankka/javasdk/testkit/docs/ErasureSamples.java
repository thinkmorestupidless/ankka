package ankka.javasdk.testkit.docs;

import ankka.javasdk.Ankka;
import ankka.javasdk.ServiceBuilder;
import ankka.javasdk.erasure.ErasureReport;
import ankka.javasdk.testkit.kinds.Players;

/** The personal data page's erasure handler, in Java. */
public final class ErasureSamples {

  private ErasureSamples() {}

  // docs:start erasure-handler
  static ServiceBuilder players() {
    return Ankka.service("players")
        .register(Players.class)
        .withErasureHandler(
            (ctx, subject) -> ErasureReport.of(ctx.storage().defaultBucket().erase(subject)));
  }
  // docs:end erasure-handler
}
