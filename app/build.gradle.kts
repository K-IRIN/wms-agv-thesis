plugins {
    application
}

dependencies {
    implementation(project(":kernel"))
    implementation(platform(libs.spring.boot.dependencies))
    implementation(libs.spring.boot.starter.web)

    testImplementation(libs.spring.boot.starter.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass.set("com.wmssim.app.WmsSimApplication")
}
