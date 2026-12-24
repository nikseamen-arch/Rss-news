pluginManagement {
    repositories {
        val mirror = System.getenv("PREMIUMNEWS_LOCAL_MAVEN")
        if (mirror.isNullOrBlank()) {
            google(); mavenCentral(); gradlePluginPortal()
        } else {
            maven { url = uri("$mirror/google"); isAllowInsecureProtocol = true; content { includeGroupByRegex("com\\.android.*"); includeGroupByRegex("androidx\\..*"); includeGroupByRegex("com\\.google\\.testing.*"); includeGroupByRegex("com\\.google\\.android.*") } }
            maven { url = uri("$mirror/central"); isAllowInsecureProtocol = true }
            maven { url = uri("$mirror/plugins"); isAllowInsecureProtocol = true }
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val mirror = System.getenv("PREMIUMNEWS_LOCAL_MAVEN")
        if (mirror.isNullOrBlank()) { google(); mavenCentral() }
        else {
            maven { url = uri("$mirror/google"); isAllowInsecureProtocol = true; content { includeGroupByRegex("com\\.android.*"); includeGroupByRegex("androidx\\..*"); includeGroupByRegex("com\\.google\\.testing.*"); includeGroupByRegex("com\\.google\\.android.*") } }
            maven { url = uri("$mirror/central"); isAllowInsecureProtocol = true }
        }
    }
}
rootProject.name = "PremiumNewsDashboard"
include(":app")
