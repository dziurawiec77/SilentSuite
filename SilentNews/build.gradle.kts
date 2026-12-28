plugins {
 id("com.android.application") version "8.9.2"
 id("org.jetbrains.kotlin.android") version "2.1.21"
}
android {
 namespace="com.silentsuite.silentnews"
 compileSdk=35
 defaultConfig { applicationId=namespace; minSdk=31; targetSdk=35; versionCode=2; versionName="1.0-alpha2" }
 sourceSets["main"].apply { java.srcDirs("src"); res.srcDirs("res"); manifest.srcFile("AndroidManifest.xml") }
}
dependencies { implementation("org.jsoup:jsoup:1.18.3") }