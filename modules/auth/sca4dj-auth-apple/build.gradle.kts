plugins {
    `java-library`
    id("com.sca4dj.build.java")
    id("com.sca4dj.build.publish")
    id("io.spring.dependency-management")
}

dependencyManagement {
    imports {
        mavenBom(
            libs.spring.boot.dependencies
                .get()
                .toString(),
        )
    }
}

dependencies {
    api(project(":modules:auth:sca4dj-auth-federation"))
    implementation(libs.spring.boot.autoconfigure)
    implementation(libs.spring.webmvc)
    implementation(libs.oauth2.oidc.sdk)
    implementation(libs.slf4j.api)
    testImplementation(project(":core:sca4dj-core-spring"))
    testImplementation(libs.spring.boot.starter.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
