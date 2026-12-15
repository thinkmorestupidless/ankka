package ankka.javasdk.spi;

import ankka.javasdk.bridge.EntityCell;
import ankka.javasdk.bridge.Effects;
import ankka.javasdk.component.Consumer;
import ankka.javasdk.component.EventSourcedEntity;
import ankka.javasdk.component.GraphConsumer;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.component.KeyedView;
import ankka.javasdk.component.TimedAction;
import ankka.javasdk.component.View;
import ankka.javasdk.component.Workflow;
import ankka.javasdk.effect.ConsumerEffects;
import ankka.javasdk.effect.EventSourcedEffects;
import ankka.javasdk.effect.GraphEffects;
import ankka.javasdk.effect.KeyValueEffects;
import ankka.javasdk.effect.KeyedViewEffects;
import ankka.javasdk.effect.StepEffects;
import ankka.javasdk.effect.TimedActionEffects;
import ankka.javasdk.effect.ViewEffects;
import ankka.javasdk.effect.WorkflowEffects;
import java.lang.reflect.Field;

/**
 * The effects a component's own {@code effects()} answers, for a builder written outside the class:
 * the Kotlin SDK's {@code effects { ... }}, an extension, cannot call a protected method. Each
 * answers exactly what the component's {@code effects()} would.
 */
@SuppressWarnings("unchecked")
public final class ComponentEffects {

  public static <S, E> EventSourcedEffects<S, E> of(EventSourcedEntity<S, E> entity) {
    return (EventSourcedEffects<S, E>) Effects.eventSourced();
  }

  public static <S> KeyValueEffects<S> of(KeyValueEntity<S> entity) {
    return (KeyValueEffects<S>) Effects.keyValue();
  }

  public static <Row> ViewEffects<Row> of(View<?, Row> view) {
    return (ViewEffects<Row>) Effects.view();
  }

  public static <Row> KeyedViewEffects<Row> of(KeyedView<Row> view) {
    return (KeyedViewEffects<Row>) Effects.keyedView();
  }

  public static <Out> ConsumerEffects<Out> of(Consumer<?, Out> consumer) {
    return (ConsumerEffects<Out>) Effects.consumer();
  }

  public static GraphEffects of(GraphConsumer<?> consumer) {
    return Effects.graph();
  }

  public static TimedActionEffects of(TimedAction action) {
    return Effects.timedAction();
  }

  public static <S> WorkflowEffects<S> of(Workflow<S> workflow) {
    return (WorkflowEffects<S>) cellOf(workflow).workflowEffects();
  }

  public static <S> StepEffects<S> stepsOf(Workflow<S> workflow) {
    return (StepEffects<S>) cellOf(workflow).stepEffects();
  }

  // A workflow's effects name its own steps, so they are its cell's, which only the class holds.
  private static final Field CELL;

  static {
    try {
      CELL = Workflow.class.getDeclaredField("cell");
      CELL.setAccessible(true);
    } catch (NoSuchFieldException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private static EntityCell cellOf(Workflow<?> workflow) {
    try {
      return (EntityCell) CELL.get(workflow);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  private ComponentEffects() {}
}
