plugins { id("org.jetbrains.kotlin.jvm") version "2.4.21" }
repositories { google(); mavenCentral() }
val sdk = files("/home/claude/android-sdk/platforms/android-36/android.jar")
dependencies {
    compileOnly(sdk)
    compileOnly("androidx.annotation:annotation:1.9.1")
    testCompileOnly(sdk)
    testRuntimeOnly(sdk)
    testRuntimeOnly(fileTree("libs") { include("*.jar") })
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
val take by tasks.registering {
    inputs.property("seed", System.getProperty("sim.seed") ?: "")
    inputs.file("/home/claude/rb/work/app/app/src/main/java/com/desk/browser/QuickTyping.kt")
    outputs.file("src/main/kotlin/com/desk/browser/QuickTyping.kt")
    doLast {
        val s = file("/home/claude/rb/work/app/app/src/main/java/com/desk/browser/QuickTyping.kt").readText()
        file("src/main/kotlin/com/desk/browser/QuickTyping.kt").writeText(s.substringBefore("/** What the engine tells the keyboard.").replace("import org.mozilla.geckoview.GeckoSession\n", "").replace("([KeyboardLink])", "").replace("(see [KeyboardLink])", "").replace("private companion object", "companion object")
            .let { t -> if (System.getProperty("sim.seed") == null) t else t
                .replace("        if (awake >= grace() || now - askedFirst >= ASLEEP) return true\n", "        if (awake >= grace() || now - askedFirst >= ASLEEP) { println(\"            FINAL awake ${'$'}awake grace ${'$'}{grace()} asked first ${'$'}{now - askedFirst} ago\"); return true }\n")
                .replace("&& news > newsThen) return true\n", "&& news > newsThen) { println(\"            QUICK takes ${'$'}takes normal ${'$'}normal flying ${'$'}flying\"); return true }\n")
                .replace("        takes = true\n", "        takes = true; println(\"            TAKEN '${'$'}{l.text}' -> '${'$'}{h.text}'\")\n") })
    }
}
tasks.named("compileKotlin") { dependsOn(take) }
tasks.test {
    maxHeapSize = "1500m"
    testLogging { showStandardStreams = true; events("failed") }
    systemProperty("robolectric.offline", "false")
    System.getProperties().filter { it.key.toString().startsWith("sim.") }.forEach { systemProperty(it.key.toString(), it.value) }
    outputs.upToDateWhen { false }
}
