package ankka.javasdk.testkit

import ankka.javasdk.SurfaceChecks

/** The Java test kit's surface, held to the same rule as the SDK's (R12). */
class TestkitSurfaceSuite extends SurfaceChecks(classOf[AnkkaTestKit], "ankka.javasdk.testkit")
