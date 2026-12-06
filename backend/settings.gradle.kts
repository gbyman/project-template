plugins {
    // JDK 25 toolchain이 로컬에 없으면 자동 다운로드 (폐쇄망에서는 제거하고 로컬 JDK 사용 - docs/AIRGAP.md 참고)
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "project-template"
