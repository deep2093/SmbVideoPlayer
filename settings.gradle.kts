pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // The SkyWing Server client kit (private GitHub Packages). The read-only token comes from
        // skywingKitUsername / skywingKitPassword in ~/.gradle/gradle.properties (CI: ORG_GRADLE_PROJECT_*);
        // never put it in the repository. Only com.skywing is looked up there.
        exclusiveContent {
            forRepository {
                // -PlocalKit=true: a kit built on this PC and not released yet (publishToMavenLocal in the server's
                // repository), for trying it only. An app file for a device is never built with it.
                if (providers.gradleProperty("localKit").orNull == "true") mavenLocal() else maven("https://maven.pkg.github.com/deep2093/skywing-server") {
                    name = "skywingKit"
                    credentials(PasswordCredentials::class)
                }
            }
            filter { includeGroup("com.skywing") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "VideoLibrary"
include(":app")

include(":schema-history")
include(":benchmarks")
