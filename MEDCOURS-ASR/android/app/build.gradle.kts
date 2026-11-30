plugins { id("com.android.application"); kotlin("android") }
val expected = providers.gradleProperty("sherpaSha256")
android {
    namespace = "org.medcours.asr"
    compileSdk = 35
    buildFeatures { buildConfig = true }
    defaultConfig {
        applicationId = "org.medcours.asr"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-alpha"
        buildConfigField("String", "SHERPA_SHA256", "\"${expected.orNull ?: "UNVERIFIED"}\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
val aar = file("libs/sherpa-onnx.aar")
tasks.register("verifySherpa") {
    doLast {
        require(aar.isFile) { "Supply a reviewed official sherpa-onnx AAR in app/libs/sherpa-onnx.aar" }
        val target = expected.orNull ?: error("Supply -PsherpaSha256=<reviewed digest>")
        require(target.matches(Regex("[0-9a-f]{64}")))
        val md = java.security.MessageDigest.getInstance("SHA-256")
        aar.inputStream().use { input -> val b=ByteArray(65536); while(true) { val n=input.read(b); if(n<0) break; md.update(b,0,n) } }
        require(md.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == target) { "AAR checksum mismatch" }
    }
}
tasks.named("preBuild").configure { dependsOn("verifySherpa") }
dependencies { implementation(project(":core")); implementation(files(aar)) }
