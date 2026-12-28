plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

group = "io.github.brucespruce"
version = "0.5.2"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

dependencies {
    // includes the Paper API and server internals
    paperweight.paperDevBundle("26.3.build.278-stable")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:deprecation")
}

tasks.processResources {
    val v = project.version.toString()
    inputs.property("version", v)
    filesMatching("plugin.yml") { expand("version" to v) }
}

// server classes, for looking up signatures with javap
tasks.register("printClasspath") {
    val cp = configurations.compileClasspath
    doLast { println("CP=" + cp.get().asPath) }
}
