import java.time.Duration
plugins { id("org.jetbrains.kotlin.jvm") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
// база Tesla и профиль Kona попадают в приложение прямо из папок проекта
sourceSets.main { resources.srcDirs(rootProject.file("dbc"), rootProject.file("profiles")) }
dependencies { testImplementation("junit:junit:4.13.2") }
tasks.test { timeout.set(Duration.ofMinutes(4)); systemProperty("out", layout.buildDirectory.dir("ui-states").get().asFile.path); testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
