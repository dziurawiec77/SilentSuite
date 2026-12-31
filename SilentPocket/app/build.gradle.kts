import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val androidApi = providers.gradleProperty("silentPocketSdk").map(String::toInt).orElse(37)

android {
    namespace = "com.silentpocket.app"
    compileSdk = androidApi.get()

    defaultConfig {
        applicationId = "com.silentpocket.app"
        minSdk = 33
        targetSdk = androidApi.get()
        versionCode = 7
        versionName = "1.0.4-beta1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val signingPath = providers.environmentVariable("SP_KEYSTORE").orNull
    if (!signingPath.isNullOrBlank()) {
        signingConfigs.create("production") {
            storeFile = file(signingPath)
            enableV2Signing = true
            enableV3Signing = true
            storePassword = providers.environmentVariable("SP_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("SP_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("SP_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (!signingPath.isNullOrBlank()) signingConfig = signingConfigs.getByName("production")
        }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        aidl = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.appcompat)
    implementation(libs.biometric)
    implementation(libs.core.ktx)
    implementation(libs.exifinterface)
    implementation(libs.core.splash)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material)
    implementation(libs.compose.ui)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.navigation)
    implementation(libs.room.runtime)
    implementation(libs.datastore)
    implementation(libs.coroutines)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.runner)
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    providers.gradleProperty("localAndroidJars").orNull?.let {
        systemProperty("robolectric.dependency.dir", it)
    }
}

// Run the same host checks for both build types.
androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}
