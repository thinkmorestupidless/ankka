package ankka.javasdk.reference;

import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.codec.Manifest;
import ankka.javasdk.component.EventSourcedEntity;
import ankka.javasdk.effect.Effect;
import java.util.Optional;

/** A node of a tree, placed under another or at the root. */
@ComponentId("tree-node")
public class TreeNode extends EventSourcedEntity<TreeNode.Placement, TreeNode.TreeEvent> {

  /** The node it is under, if any. */
  @Manifest("tree-node")
  public record Placement(Optional<String> under) {}

  @Manifest("tree-event")
  public sealed interface TreeEvent {
    record Placed(Optional<String> under) implements TreeEvent {}
  }

  @Override
  protected Placement emptyState() {
    return new Placement(Optional.empty());
  }

  @Override
  protected Placement applyEvent(Placement state, TreeEvent event) {
    return switch (event) {
      case TreeEvent.Placed placed -> new Placement(placed.under());
    };
  }

  /** Places the node under {@code under}; an empty name is the root. */
  @Command("place")
  public Effect<String> place(String under) {
    var parent = Optional.ofNullable(under).filter(u -> !u.isEmpty());
    return effects().persist(new TreeEvent.Placed(parent)).thenReply("placed");
  }
}
