plugins { id("com.android.application") }
android {
    namespace = "carboncan.app"
    compileSdk = 37
    defaultConfig { applicationId = "local.carboncan"; minSdk = 26; targetSdk = 37; versionCode = 7; versionName = "0.6.1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { release { isMinifyEnabled = false } }
    lint { abortOnError = true; checkReleaseBuilds = false }
}
dependencies { implementation(project(":core")) }
