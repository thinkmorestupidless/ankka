package ankka.javasdk.testkit.kinds.broken;

import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Source;
import ankka.javasdk.client.ViewQuery;
import ankka.javasdk.component.ChangeSource;
import ankka.javasdk.component.KeyedChange;
import ankka.javasdk.component.KeyedView;
import ankka.javasdk.component.View;
import ankka.javasdk.effect.KeyedViewEffect;
import ankka.javasdk.effect.ViewEffect;
import ankka.javasdk.testkit.kinds.Checkout;
import ankka.javasdk.testkit.kinds.TreeNode;

/** Views declared wrongly, each in a way the service refuses at start. */
public final class BrokenViews {
  private BrokenViews() {}

  public record Row(String name) {}

  /** Twice the same query name. */
  @ComponentId("twice")
  public static class Twice extends View<TreeNode.Placed, Row> {
    public static final ViewQuery A = ViewQuery.declare("same", "SELECT payload FROM x");
    public static final ViewQuery B = ViewQuery.declare("same", "SELECT payload FROM y");

    @Override
    protected ChangeSource<TreeNode.Placed> source() {
      return ChangeSource.of(TreeNode.class);
    }

    @Override
    protected ViewEffect<Row> onChange(TreeNode.Placed placed) {
      return effects().updateRow(new Row(placed.name()));
    }
  }

  /** A source method of three parameters, and one naming both a class and a topic. */
  @ComponentId("misshapen")
  public static class Misshapen extends KeyedView<Row> {
    @Source(TreeNode.class)
    public KeyedViewEffect<Row> three(TreeNode.Placed p, KeyedChange<Row> c, String extra) {
      return effects().ignore();
    }

    @Source(value = TreeNode.class, topic = "nodes")
    public KeyedViewEffect<Row> both(TreeNode.Placed p) {
      return effects().ignore();
    }
  }

  /** Reads a workflow with the entity factory. */
  @ComponentId("reads-workflow-as-entity")
  public static class ReadsWorkflowAsEntity extends View<Checkout.State, Row> {
    @Override
    protected ChangeSource<Checkout.State> source() {
      return ChangeSource.of(Checkout.class);
    }

    @Override
    protected ViewEffect<Row> onChange(Checkout.State state) {
      return effects().ignore();
    }
  }
}
