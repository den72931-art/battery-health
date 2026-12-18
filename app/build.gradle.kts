plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
}
val signingStoreFile = System.getenv("VOLTPULSE_KEYSTORE_FILE")
val signingStorePassword = System.getenv("VOLTPULSE_KEYSTORE_PASSWORD")
val signingKeyAlias = System.getenv("VOLTPULSE_KEY_ALIAS")
val signingKeyPassword = System.getenv("VOLTPULSE_KEY_PASSWORD")
val hasStableSigning = !signingStoreFile.isNullOrBlank() &&
    !signingStorePassword.isNullOrBlank() &&
    !signingKeyAlias.isNullOrBlank() &&
    !signingKeyPassword.isNullOrBlank()

android {
 namespace="com.voltpulse.app"
 compileSdk=35
 defaultConfig {
  applicationId="com.voltpulse.app"
  minSdk=26
  targetSdk=35
  versionCode=7
  versionName="0.6.0"
 }
 buildFeatures { buildConfig=true }
 testOptions { unitTests.isIncludeAndroidResources = false }
 signingConfigs {
  if (hasStableSigning) {
   create("stable") {
    storeFile=file(signingStoreFile!!)
    storePassword=signingStorePassword
    keyAlias=signingKeyAlias
    keyPassword=signingKeyPassword
   }
  }
 }
 buildTypes {
  debug {
   if (hasStableSigning) signingConfig=signingConfigs.getByName("stable")
  }
  release {
   isMinifyEnabled=false
   if (hasStableSigning) signingConfig=signingConfigs.getByName("stable")
  }
 }
 compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget="17" }
}

dependencies { testImplementation("junit:junit:4.13.2") }

