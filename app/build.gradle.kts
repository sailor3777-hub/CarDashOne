plugins { id("com.android.application") }
android {
    namespace = "carboncan.app"
    compileSdk = 37
    defaultConfig { applicationId = "local.carboncan"; minSdk = 26; targetSdk = 37; versionCode = 13; versionName = "0.7.1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { release { isMinifyEnabled = false } }
    lint { abortOnError = true; checkReleaseBuilds = false }
}
// имя файла: CarDashOne<версия>.apk
androidComponents { onVariants { v -> v.outputs.forEach { it.outputFileName.set(it.versionName.map { n -> "CarDashOne$n.apk" }) } } }
dependencies { implementation(project(":core")) }
