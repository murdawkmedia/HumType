plugins { id("com.android.application") }
val selectedAbis = providers.gradleProperty("localVoiceAbi").orElse("arm64-v8a,x86_64").get().split(",")
require(selectedAbis.isNotEmpty() && selectedAbis.all { it in listOf("arm64-v8a", "x86_64") }) { "Unsupported LocalVoice ABI" }
android {
 useLibrary("android.test.runner", false)
 useLibrary("android.test.base", false)
 namespace = "com.murdawkmedia.humtype"
 compileSdk = 37
 defaultConfig { applicationId = "com.murdawkmedia.humtype"; minSdk = 33; targetSdk = 37; versionCode = 12; versionName = "0.1.0-alpha12"; testInstrumentationRunner = "com.murdawkmedia.humtype.LocalVoiceTestRunner"; ndk { abiFilters += selectedAbis } }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 signingConfigs { create("personal") {
   val keys = System.getenv("LOCAL_VOICE_SIGNING_DIR")?.let { file(it) }
   if (keys != null && keys.resolve("local-voice.jks").isFile) {
    storeFile = keys.resolve("local-voice.jks")
    storePassword = keys.resolve("store-password").readText().trim()
    keyAlias = "localvoice"; keyPassword = storePassword
   }
 } }
 buildTypes { getByName("release") { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("personal").takeIf { it.storeFile != null } } }
 sourceSets { getByName("androidTest") { assets.srcDir("src/test/resources") } }
 packaging { jniLibs { useLegacyPackaging = false } }
}
dependencies { implementation("org.jetbrains.kotlin:kotlin-stdlib:2.2.10"); implementation(files("libs/sherpa-onnx-1.13.8.aar")); testImplementation("junit:junit:4.13.2") }

val textLibraries = selectedAbis.map { file("src/main/jniLibs/$it/liblocal_voice_text.so") }
tasks.named("preBuild") { doFirst { require(textLibraries.all { it.isFile }) { "Run tools/build-text.sh first" } } }
