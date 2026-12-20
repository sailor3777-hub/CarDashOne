# окружение сборки: source env.sh
# Свои пути к JDK, SDK и Gradle держите в env.local.sh (в Git не попадает), иначе берутся из системы.
G() { gradle --console=plain "$@"; }
[ -f env.local.sh ] && . ./env.local.sh
