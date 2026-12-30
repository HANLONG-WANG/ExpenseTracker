import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
    alias(libs.plugins.ksp)
}
// Keep the release identity outside the checkout. Debug builds need no release secrets.
val releaseSigningDirectory = providers.environmentVariable("YOHAKU_SIGNING_DIR")
    .orElse("${System.getProperty("user.home")}/.local/share/yohaku/signing")
val releaseSigningPassword = providers.provider {
    file("${releaseSigningDirectory.get()}/store-password")
        .takeIf { it.isFile }?.readText()?.trimEnd()
}

// One source per variant. In particular, never attest a file key with an environment flag.
val mapsDirectory = File(providers.environmentVariable("YOHAKU_MAPS_DIR")
    .orElse("${System.getProperty("user.home")}/.local/share/yohaku/maps").get())

fun mapsProperties(variant: String): Properties? {
    val repository = rootProject.projectDir.parentFile.canonicalFile
    val directory = mapsDirectory.canonicalFile
    require(mapsDirectory.isAbsolute && !mapsDirectory.normalize().startsWith(repository) &&
        !directory.startsWith(repository) && (!directory.exists() || directory.isDirectory)) {
        "YOHAKU_MAPS_DIR must be an absolute directory outside the repository"
    }
    val config = directory.resolve("yohaku-maps-$variant.properties")
    if (Files.notExists(config.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
    require(Files.isRegularFile(config.toPath(), LinkOption.NOFOLLOW_LINKS)) {
        "Expected a regular external maps properties file for $variant"
    }
    return try {
        Properties().apply { config.reader().use { load(it) } }
    } catch (_: IOException) {
        throw GradleException("Cannot read maps properties for $variant")
    } catch (_: IllegalArgumentException) {
        throw GradleException("Malformed maps properties for $variant")
    }
}

android {
    namespace = "com.yohaku.expensetracker"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yohaku.expensetracker"
        minSdk = 29
        targetSdk = 37
        versionCode = providers.gradleProperty("yohakuVersionCode").orElse("17").get().toInt()
        versionName = providers.gradleProperty("yohakuVersionName").orElse("1.4.0").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        create("release") {
            storeFile = file("${releaseSigningDirectory.get()}/release.p12")
            storeType = "PKCS12"
            storePassword = releaseSigningPassword.orNull
            keyAlias = "yohaku-release"
            keyPassword = releaseSigningPassword.orNull
        }
    }
    buildTypes {
        configureEach {
            val config = mapsProperties(name)
            val prefix = "YOHAKU_${name.uppercase()}_"
            fun setting(field: String) = config?.getProperty(field, "")
                ?: providers.environmentVariable(prefix + field).orElse("").get()

            val verified = setting("MAPS_VERIFIED")
            require(verified in listOf("", "true", "false")) {
                "Invalid MAPS_VERIFIED for $name: expected true, false or an empty value"
            }
            val maps = setting("MAPS_KEY").takeIf { verified == "true" }.orEmpty()
            require(maps.matches(Regex("[a-zA-Z0-9_-]*"))) { "Invalid MAPS_KEY for $name" }
            manifestPlaceholders["travelMapsKey"] = maps
            buildConfigField("boolean", "TRAVEL_MAPS", maps.isNotEmpty().toString())
            val places = setting("PLACES")
            require(places.isEmpty() || places != setting("MAPS_KEY")) {
                "PLACES requires a separate key for $name"
            }
            val routes = setting("ROUTES")
            require(routes.isEmpty() || routes != setting("MAPS_KEY") && routes != places) {
                "ROUTES requires a separate key for $name"
            }
            for (channel in listOf("PLACES", "ROUTES")) {
                val value = setting(channel)
                require(value.matches(Regex("[a-zA-Z0-9_.:;,=+/-]*"))) { "Invalid $channel for $name" }
                buildConfigField("String", "TRAVEL_$channel", "\"$value\"")
            }
        }
        debug { applicationIdSuffix = ".dev" }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            // Ship 64-bit ARM only; debug keeps every ABI so the x86_64 emulator can run tests.
            ndk { abiFilters += "arm64-v8a" }
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets.getByName("androidTest").assets.srcDir("schemas")
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // QNN HTP loads its Hexagon skel libraries from the extracted native library directory.
        jniLibs.useLegacyPackaging = true
    }
    androidResources { noCompress += "onnx" }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // Gradle's -D properties are not automatically forwarded to the forked test JVM.
    systemProperty("yohaku.updateCapabilities", providers.systemProperty("yohaku.updateCapabilities").orElse("false").get())
    systemProperty("yohaku.repositoryRoot", rootProject.projectDir.parentFile.absolutePath)
    inputs.files(
        rootProject.file("../docs/formats/examples/capabilities.valid.json"),
        rootProject.file("../docs/android-cloud-handoff-package/formats/examples/capabilities.valid.json")
    ).withPropertyName("commandCapabilityExamples").withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation(libs.activity)
    implementation(libs.viewmodel)
    implementation(libs.lifecycle)
    implementation(libs.room)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.work)
    implementation(libs.maplibre)
    implementation("com.google.android.gms:play-services-maps:19.2.0")
    debugImplementation(libs.onnxruntime.cpu)
    releaseImplementation(libs.onnxruntime.qnn)
    implementation(libs.opencv)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(libs.serialization)
    implementation("androidx.core:core-ktx:1.18.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
