# окружение сборки: source env.sh
export JAVA_HOME=/path/to/android/jdk ANDROID_HOME='<Android>\sdk' GRADLE_USER_HOME='<Android>\gradle-home'
G() { /path/to/android/gradle/bin/gradle --offline --console=plain "$@"; }
