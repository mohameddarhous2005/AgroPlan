plugins {
  id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose")
}

val fixedKeystorePath = providers.environmentVariable("KEYSTORE_PATH").orNull
val fixedKeystorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val fixedKeyAlias = providers.environmentVariable("KEY_ALIAS").orNull
val fixedKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
val hasFixedSigning = listOf(
  fixedKeystorePath,
  fixedKeystorePassword,
  fixedKeyAlias,
  fixedKeyPassword
).all { !it.isNullOrBlank() }

android {
  namespace = "com.agroplan"; compileSdk = 34
  defaultConfig { applicationId = "com.agroplan"; minSdk = 26; targetSdk = 34; versionCode = 3; versionName = "0.3" }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
  buildFeatures { compose = true }
  if (hasFixedSigning) {
    signingConfigs {
      create("fixed") {
        storeFile = file(fixedKeystorePath!!)
        storePassword = fixedKeystorePassword
        keyAlias = fixedKeyAlias
        keyPassword = fixedKeyPassword
      }
    }
    buildTypes {
      getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
      getByName("release") { signingConfig = signingConfigs.getByName("fixed") }
    }
  }
}
dependencies {
  implementation(platform("androidx.compose:compose-bom:2024.09.00"))
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.animation:animation")
  implementation("androidx.compose.material:material-icons-core")
  implementation("androidx.activity:activity-compose:1.9.2")
  implementation("androidx.core:core-ktx:1.13.1")
  implementation("androidx.exifinterface:exifinterface:1.3.7")
  implementation("androidx.camera:camera-camera2:1.4.2")
  implementation("androidx.camera:camera-lifecycle:1.4.2")
  implementation("androidx.camera:camera-view:1.4.2")
  implementation("androidx.camera:camera-extensions:1.4.2")
  implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
  implementation("androidx.work:work-runtime-ktx:2.9.1")
  implementation("com.google.android.gms:play-services-auth:22.0.0")
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.json:json:20240303")
}
