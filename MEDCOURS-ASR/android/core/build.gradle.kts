plugins { kotlin("jvm") }
kotlin {
    jvmToolchain(17)
    sourceSets.main { kotlin.srcDir("../../kotlin"); kotlin.exclude("*Test.kt", "Test.kt") }
}
