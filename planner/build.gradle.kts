plugins { id("org.jetbrains.kotlin.jvm") }
kotlin { jvmToolchain(17) }

// The planner tests are a plain main() harness (no JUnit). `gradle :planner:runTests` runs them
// and fails the build if any test fails.
val runTests by tasks.registering(JavaExec::class) {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("planner.PlannerTestsKt")
}
tasks.named("check") { dependsOn(runTests) }
