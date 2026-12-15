package ankka.javasdk.effect;

import ankka.javasdk.Done;
import ankka.javasdk.client.NoInputStepRef;
import ankka.javasdk.client.StepRef;

/** A workflow command's change, waiting for its transition or its reply. */
public interface WorkflowBuilder<S> {

  <W, I> WorkflowBuilder<S> transitionTo(StepRef<W, I> step, I input);

  <W> WorkflowBuilder<S> transitionTo(NoInputStepRef<W> step);

  <R> Effect<R> thenReply(R reply);

  Effect<S> thenReplyState();

  Effect<Done> thenDone();

  /** Make the change, and send no reply. */
  <R> Effect<R> thenNoReply();
}
