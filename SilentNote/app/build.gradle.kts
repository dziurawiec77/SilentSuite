plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val releaseName = providers.fileContents(rootProject.layout.projectDirectory.file("VERSION")).asText.get().trim()
require(Regex("""[1-9][0-9]{0,4}\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)""").matches(releaseName))
val (major, minor, patch) = releaseName.split('.').map { it.toInt() }
android {
    namespace = "pl.silentnote"
    compileSdk = 36
    testBuildType = if (providers.gradleProperty("probeRelease").isPresent) "release" else "debug"
    defaultConfig {
        applicationId = "pl.silentnote"
        minSdk = 33
        targetSdk = 36
        versionCode = major * 10000 + minor * 100 + patch
        versionName = releaseName
        testInstrumentationRunner = "pl.silentnote.Probe"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            if (providers.gradleProperty("localApk").isPresent) applicationIdSuffix = ".local"
            if (providers.gradleProperty("probeRelease").isPresent) signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "rules.pro")
        }
    }
    packaging.resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
}
kotlin { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
dependencies {
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    testImplementation("junit:junit:4.13.2")
}

// Optional host-side Android tests. No Robolectric dependencies are packaged in the app.
if (providers.gradleProperty("uiTests").isPresent) {
    android.sourceSets.getByName("test").java.srcDir("src/uiTest/java")
    android.testOptions.unitTests.isIncludeAndroidResources = true
    dependencies { testImplementation("org.robolectric:robolectric:4.16.1") }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "1500m"
        providers.gradleProperty("uiJavaHome").orNull?.let { executable = "$it/bin/java" }
        providers.gradleProperty("uiSdkDir").orNull?.let { systemProperty("robolectric.dependency.dir",it) }
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
}
