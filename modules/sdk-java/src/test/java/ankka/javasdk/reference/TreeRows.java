package ankka.javasdk.reference;

import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.client.ViewQuery;
import ankka.javasdk.codec.Manifest;
import ankka.javasdk.component.ChangeSource;
import ankka.javasdk.component.View;
import ankka.javasdk.effect.ViewEffect;
import java.util.Optional;

/** One row per node, walked by a declared recursive query and watched by another. */
@ComponentId("tree-rows")
public class TreeRows extends View<TreeNode.TreeEvent, TreeRows.TreeRow> {

  @Manifest("tree-row")
  public record TreeRow(String key, Optional<String> under) {}

  private static final String TABLE = ViewQuery.tableOf(TreeRows.class);

  // docs:start declared-queries
  // docs:start declared-recursive-query
  /** Every row under the row {@code row}, to any depth, by key: the same in every language. */
  public static final ViewQuery UNDER =
      ViewQuery.declare(
          "under",
          "WITH RECURSIVE below AS (\n"
              + "  SELECT row_key, payload FROM "
              + TABLE
              + " WHERE payload::jsonb->>'under' = :row\n"
              + "  UNION\n"
              + "  SELECT n.row_key, n.payload FROM "
              + TABLE
              + " n JOIN below b ON n.payload::jsonb->>'under' = b.row_key\n"
              + ")\n"
              + "SELECT payload FROM below ORDER BY row_key");
  // docs:end declared-recursive-query

  // docs:start watched-query
  /** Every row, by key, watchable: the same statement in every language. */
  public static final ViewQuery ALL_ROWS =
      ViewQuery.declare("all-rows", "SELECT row_key, payload FROM " + TABLE + " ORDER BY row_key")
          .watched();
  // docs:end watched-query
  // docs:end declared-queries

  @Override
  protected ChangeSource<TreeNode.TreeEvent> source() {
    return ChangeSource.of(TreeNode.class);
  }

  @Override
  protected ViewEffect<TreeRow> onChange(TreeNode.TreeEvent event) {
    return switch (event) {
      case TreeNode.TreeEvent.Placed placed ->
          effects().updateRow(new TreeRow(updateContext().subject(), placed.under()));
    };
  }
}
