description = "Spring Boot 3 starter for SSOJet: login, callback and logout with Spring Security"

dependencies {
    api(project(":ssojet-java"))
    implementation(platform(libs.spring.boot.dependencies))
    testImplementation(platform(libs.spring.boot.dependencies))
    api("org.springframework.boot:spring-boot-autoconfigure")
    api("org.springframework.boot:spring-boot-starter-security")
    api("org.springframework.boot:spring-boot-starter-web")
    annotationProcessor(platform(libs.spring.boot.dependencies))
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")
    annotationProcessor("org.springframework.boot:spring-boot-autoconfigure-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation(libs.wiremock)
}

tasks.named<Jar>("jar") {
    manifest { attributes("Automatic-Module-Name" to "com.ssojet.spring") }
}

publishing.publications.named<MavenPublication>("maven") {
    pom {
        name.set("SSOJet Spring Boot Starter")
        description.set(project.description)
    }
}
