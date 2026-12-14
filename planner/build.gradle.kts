import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { id("org.jetbrains.kotlin.jvm") }

// No toolchain: use whatever JDK (17+) runs Gradle, and just target Java 17 bytecode.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// The planner tests are a plain main() harness (no JUnit). `gradle :planner:runTests` runs them
// and fails the build if any test fails.
val runTests by tasks.registering(JavaExec::class) {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("planner.PlannerTestsKt")
}
tasks.named("check") { dependsOn(runTests) }
