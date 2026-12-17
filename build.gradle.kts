import net.ltgt.gradle.errorprone.errorprone

plugins {
    base
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.errorprone) apply false
}

allprojects {
    group = "com.ssojet"
    version = "0.1.0-SNAPSHOT"
}

val catalog = the<VersionCatalogsExtension>().named("libs")

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    apply(plugin = "jacoco")
    apply(plugin = "checkstyle")
    apply(plugin = "com.diffplug.spotless")
    apply(plugin = "net.ltgt.errorprone")

    extensions.configure<JavaPluginExtension> {
        withSourcesJar()
        withJavadocJar()
    }

    dependencies {
        "errorprone"(catalog.findLibrary("errorprone-core").get())
        "testImplementation"(platform(catalog.findLibrary("junit-bom").get()))
        "testImplementation"(catalog.findLibrary("junit-jupiter").get())
        "testImplementation"(catalog.findLibrary("assertj-core").get())
        "testRuntimeOnly"(catalog.findLibrary("junit-platform-launcher").get())
    }

    tasks.withType<JavaCompile>().configureEach {
        // Java 17 bytecode and API, whatever JDK runs the build.
        options.release.set(17)
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-Werror", "-parameters"))
        options.errorprone {
            disableWarningsInGeneratedCode.set(true)
            // Tests use deliberately unusual values (fixed clocks, raw strings).
            if (name.contains("Test")) {
                disable("JavaTimeDefaultTimeZone", "UnusedVariable", "StringSplitter", "CanonicalDuration")
            }
        }
    }

    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).apply {
            addStringOption("Xdoclint:all,-missing", "-quiet")
            encoding = "UTF-8"
        }
    }

    tasks.withType<Jar>().configureEach {
        manifest {
            attributes(
                "Implementation-Title" to project.name,
                "Implementation-Version" to project.version,
                "Implementation-Vendor" to "SSOJet",
            )
        }
    }

    val toolchains = extensions.getByType<JavaToolchainService>()
    tasks.named<Test>("test") {
        useJUnitPlatform()
        // -PtestJavaVersion=17 runs the tests on another JDK (CI checks 17).
        providers.gradleProperty("testJavaVersion").orNull?.let { v ->
            javaLauncher.set(
                toolchains.launcherFor {
                    languageVersion.set(JavaLanguageVersion.of(v.toInt()))
                },
            )
        }
        finalizedBy("jacocoTestReport")
    }

    extensions.configure<JacocoPluginExtension> {
        toolVersion = catalog.findVersion("jacoco").get().requiredVersion
    }

    tasks.named<JacocoReport>("jacocoTestReport") {
        dependsOn("test")
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
    }

    val coverageCheck =
        tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
            dependsOn("test")
            violationRules {
                rule {
                    limit {
                        counter = "LINE"
                        minimum = "0.90".toBigDecimal()
                    }
                    limit {
                        counter = "BRANCH"
                        minimum = "0.80".toBigDecimal()
                    }
                }
            }
        }
    tasks.named("check") { dependsOn(coverageCheck) }

    extensions.configure<CheckstyleExtension> {
        toolVersion = catalog.findVersion("checkstyle").get().requiredVersion
        configFile = rootProject.file("config/checkstyle/checkstyle.xml")
        isIgnoreFailures = false
        maxWarnings = 0
    }

    extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        java {
            googleJavaFormat(catalog.findVersion("google-java-format").get().requiredVersion)
            removeUnusedImports()
            trimTrailingWhitespace()
            endWithNewline()
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint()
        }
    }

    extensions.configure<PublishingExtension> {
        publications {
            create<MavenPublication>("maven") {
                from(components["java"])
                versionMapping {
                    usage("java-api") { fromResolutionOf("runtimeClasspath") }
                    usage("java-runtime") { fromResolutionResult() }
                }
                pom {
                    url.set("https://github.com/ssojet/ssojet-java")
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://opensource.org/licenses/MIT")
                        }
                    }
                    organization {
                        name.set("SSOJet")
                        url.set("https://ssojet.com")
                    }
                    developers {
                        developer {
                            name.set("SSOJet")
                            organization.set("SSOJet")
                            organizationUrl.set("https://ssojet.com")
                        }
                    }
                    scm {
                        url.set("https://github.com/ssojet/ssojet-java")
                        connection.set("scm:git:https://github.com/ssojet/ssojet-java.git")
                    }
                    issueManagement {
                        system.set("GitHub")
                        url.set("https://github.com/ssojet/ssojet-java/issues")
                    }
                }
            }
        }
        // Local only: `./gradlew publishToMavenLocal` or the build/repo folder.
        repositories {
            maven {
                name = "buildRepo"
                url = uri(rootProject.layout.buildDirectory.dir("repo"))
            }
        }
    }
}
