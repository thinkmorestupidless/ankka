package ankka.javasdk.testkit;

import ankka.javasdk.Done;
import ankka.javasdk.client.CommandRef;
import ankka.javasdk.client.NoArgRef;
import ankka.javasdk.testkit.kinds.Players;

/** Method references to the players' handlers (feature 042). */
final class PlayerRefs {

  static final CommandRef<Players, String, Done> register = Players::register;
  static final NoArgRef<Players, String> email = Players::email;

  private PlayerRefs() {}
}
