rootProject.name = "ssojet-java-parent"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

include("ssojet-java", "ssojet-spring-boot-starter")
