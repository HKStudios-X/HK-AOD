plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release signing from signing/key.properties (local only, gitignored).
// Without that file the release build stays unsigned, as before.
import java.util.Properties

val signingProps = Properties().apply {
    val propsFile = rootProject.file("signing/key.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}
val hasSigningProps = signingProps.getProperty("storeFile") != null

android {
    namespace = "com.hktamizhan.hkaod"
    compileSdk = 35

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.9" // Idhu unga Kotlin version-oda match aaganum
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    defaultConfig {
        applicationId = "com.hktamizhan.hkaod"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
//    android.applicationVariants.all {
//        val variant = this
//        assembleProvider.configure {
//            doLast {
//                variant.outputs.all {
//                    // We cast this to BaseVariantOutput to access the 'outputFile' property
//                    val output = this as com.android.build.gradle.api.BaseVariantOutput
//                    val outputDir = file("D:/apks")
//
//                    if (!outputDir.exists()) {
//                        outputDir.mkdirs()
//                    }
//
//                    copy {
//                        from(output.outputFile)
//                        into(outputDir)
//                        // This renames the file to include the build type (debug/release)
//                        rename { "MyCustomApp-${variant.name}.apk" }
//                    }
//                    println("Successfully copied APK to: F:/apks")
//                }
//            }
//        }
//    }

    signingConfigs {
        if (hasSigningProps) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (hasSigningProps) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    lint {
        checkReleaseBuilds = true
        abortOnError = true
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation("androidx.compose.material:material-icons-extended")
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation("com.airbnb.android:lottie-compose:6.4.0")
    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

}