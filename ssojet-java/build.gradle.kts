description = "SSOJet SDK for Java: OIDC login, Management API and webhook verification"

dependencies {
    implementation(platform(libs.jackson.bom))
    api(libs.jackson.databind)
    api(libs.nimbus.jose.jwt)

    testImplementation(libs.wiremock)
}

tasks.named<Jar>("jar") {
    manifest { attributes("Automatic-Module-Name" to "com.ssojet") }
}

publishing.publications.named<MavenPublication>("maven") {
    pom {
        name.set("SSOJet Java SDK")
        description.set(project.description)
    }
}
