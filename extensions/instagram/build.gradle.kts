android {
    namespace = "app.morphe.extension.instagram"

    defaultConfig {
        minSdk = 26
    }
}

dependencies {
    compileOnly(project(":extensions:shared:library"))
    compileOnly(project(":extensions:instagram:stub"))
    compileOnly(libs.morphe.extensions.library)
    compileOnly(libs.annotation)
    compileOnly(libs.appcompat)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation(libs.appcompat)
    testImplementation(project(":extensions:shared:library"))
    testImplementation(libs.morphe.extensions.library)
    testRuntimeOnly(project(":extensions:instagram:stub"))
}

tasks.withType<Test>().configureEach {
    inputs.file(rootProject.file("patches/src/main/kotlin/app/crimera/patches/instagram/utils/Constants.kt"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(rootProject.fileTree("docs/mappings") { include("*.json") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
