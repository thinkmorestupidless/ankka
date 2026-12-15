package ankka.agent.javasdk

import ankka.javasdk.SurfaceChecks

/** The Java agent module's surface, held to the same rule as the SDK's (R12, T019). */
class AgentSurfaceSuite extends SurfaceChecks(classOf[Agent], "ankka.agent.javasdk")
