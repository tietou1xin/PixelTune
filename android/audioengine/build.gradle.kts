plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = false
    }
}

// 开发用：命令行转换（不打包进 Android APK）
tasks.register<JavaExec>("convert") {
    group = "tools"
    description = "Convert a WAV file with the chiptune engine"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.pixeltune.audio.cli.EngineCli")
    args = ((project.findProperty("cliArgs") as String?) ?: "")
        .split(" ").filter { it.isNotBlank() }
}

// 开发用：乐谱（MIDI）→ 8-bit
tasks.register<JavaExec>("score") {
    group = "tools"
    description = "Convert a score file (MIDI) into chiptune"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.pixeltune.audio.cli.ScoreCli")
    args = ((project.findProperty("scoreArgs") as String?) ?: "")
        .split(" ").filter { it.isNotBlank() }
}
