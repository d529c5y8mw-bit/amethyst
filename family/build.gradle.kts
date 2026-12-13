plugins {
    alias(libs.plugins.androidApplication)
}

// Use the same JNI entry points as Amethyst, without its application graph.
val artiBridge = tasks.register<Sync>("copyArtiBridge") {
    from(rootProject.file("amethyst/src/main/java")) {
        include("com/vitorpamplona/amethyst/ui/tor/ArtiNative.kt")
    }
    into(layout.buildDirectory.dir("generated/arti"))
}

android {
    namespace = "org.amethyst.familytest"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "org.amethyst.familytest"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "0.1-test"
    }
    sourceSets["main"].jniLibs.srcDir(rootProject.file("amethyst/src/main/jniLibs"))
    packaging.jniLibs.excludes += "**/libzxingcpp_android.so"
    packaging.resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
}
android.sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated/arti").get().asFile)
tasks.named("preBuild") { dependsOn(artiBridge) }

dependencies {
    implementation(libs.quartz)
    implementation(libs.marmot)
    implementation(libs.mls.kmp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.secp256k1.kmp.jni.jvm)
}
