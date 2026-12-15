package ankka.agent.javasdk.fixtures;

import ankka.agent.javasdk.Agent;
import ankka.agent.javasdk.AgentEffect;
import ankka.agent.javasdk.AgentSettings;
import ankka.agent.javasdk.McpServer;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;

/** An agent offering an MCP server's tools, whose results must not leak a password. */
@ComponentId("researcher")
public class Researcher extends Agent {

  /** The server's address, which the suite knows only once the server is listening. */
  public static volatile String serverUrl = "http://127.0.0.1:1/mcp";

  @Override
  protected AgentSettings settings() {
    return AgentSettings.defaults()
        .role("researcher")
        .mcpServer(McpServer.at("docs", serverUrl))
        .resultGuardrail(new NoPasswords());
  }

  @Command("research")
  public AgentEffect<String> research(String question) {
    return effects().userMessage(question).thenReply();
  }
}
