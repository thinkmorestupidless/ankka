val ankkaVersion = extra["ankkaVersion"] as String

dependencies {
    api(project(":ankka-kotlin"))
    api("cloud.ankka:ankka-java-testkit:$ankkaVersion")
}
