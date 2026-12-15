package ankka.agent.javasdk.fixtures;

import ankka.agent.javasdk.Agent;
import ankka.agent.javasdk.AgentEffect;
import ankka.agent.javasdk.StreamEffect;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Stream;

/** An agent declared wrongly in three ways, each of which a start reports. */
@ComponentId("broken")
public class Broken extends Agent {

  @Command("answer")
  public String answer(String question) {
    return question;
  }

  @Command("pair")
  public AgentEffect<String> pair(String first, String second) {
    return effects().userMessage(first + second).thenReply();
  }

  @Stream("talk")
  public StreamEffect talk() {
    return effects().userMessage("hello").thenStream();
  }
}
