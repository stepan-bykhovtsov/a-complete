import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.changelog")
    id("org.jetbrains.intellij.platform")
    id("info.solidsoft.pitest") version "1.19.0"
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    testImplementation(libs.junit)

    intellijPlatform {
        intellijIdea("2026.2.4")
        testFramework(TestFrameworkType.Platform)
    }
}

pitest {
    pitestVersion.set("1.22.1")
    targetClasses.set(listOf("dev.bykhovtsov.acomplete.*"))
    targetTests.set(listOf("dev.bykhovtsov.acomplete.*Test"))
    excludedTestClasses.set(listOf("dev.bykhovtsov.acomplete.StealthPlatformIntegrationTest"))
    excludedClasses.set(
        listOf(
            "dev.bykhovtsov.acomplete.settings.ACompleteConfigurable*",
            "dev.bykhovtsov.acomplete.notification.ACompleteNotifier*",
            "dev.bykhovtsov.acomplete.mention.FileMentionCompletionContributor*",
            "dev.bykhovtsov.acomplete.mention.FileMentionTypedHandler*",
            "dev.bykhovtsov.acomplete.actions.GenerateCodeAction*",
            "dev.bykhovtsov.acomplete.stealth.StealthSessionManager*",
            "dev.bykhovtsov.acomplete.stealth.StealthStatusBarWidget*",
            "dev.bykhovtsov.acomplete.stealth.StealthTypedActionHandler*",
            "dev.bykhovtsov.acomplete.stealth.StealthEnterHandler*",
            "dev.bykhovtsov.acomplete.stealth.StealthGenerateAction*",
            "dev.bykhovtsov.acomplete.stealth.StealthBypassAction*",
            "dev.bykhovtsov.acomplete.stealth.StealthResumeAction*"
        )
    )
    threads.set(4)
    mutationThreshold.set(75)
    outputFormats.set(listOf("HTML", "XML"))
    useClasspathFile.set(true)
    timestampedReports.set(false)
}

tasks.withType<info.solidsoft.gradle.pitest.PitestTask>().configureEach {
    notCompatibleWithConfigurationCache("gradle-pitest-plugin launchClasspath is not configuration-cache serializable on Gradle 9")
    additionalClasspath.from(
        configurations.named("intellijPlatformClasspath"),
        configurations.named("intellijPlatformTestClasspath")
    )
}
