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
android {
    namespace = "com.yohaku.expensetracker"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yohaku.expensetracker"
        minSdk = 29
        targetSdk = 37
        versionCode = providers.gradleProperty("yohakuVersionCode").orElse("9").get().toInt()
        versionName = providers.gradleProperty("yohakuVersionName").orElse("1.2.0").get()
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
            val variant=name.uppercase()
            val maps=providers.environmentVariable("YOHAKU_${variant}_MAPS_KEY").orElse("").get()
            manifestPlaceholders["travelMapsKey"]=maps
            buildConfigField("boolean","TRAVEL_MAPS",(maps.isNotEmpty() && providers.environmentVariable("YOHAKU_${variant}_MAPS_VERIFIED").orNull=="true").toString())
            for(channel in listOf("PLACES","ROUTES","LIMITS")){
                val value=providers.environmentVariable("YOHAKU_${variant}_$channel").orElse("").get()
                require(value.matches(Regex("[a-zA-Z0-9_.:;,=+/-]*")))
                buildConfigField("String","TRAVEL_$channel","\"$value\"")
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
