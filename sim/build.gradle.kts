plugins {
    application
}

dependencies {
    implementation(project(":kernel"))
    implementation(libs.snakeyaml)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass.set("com.wmssim.sim.Main")
}
