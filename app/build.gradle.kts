plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Fails every build of this module unless the Liquid Games catalog is present and valid (see the script for the rules).
apply(from = rootProject.file("gradle/catalog-guard.gradle.kts"))

android {
    namespace = "com.liquidos.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.liquidos.launcher"
        minSdk = 28
        // Deliberately 28: Android 9 then grants legacy immersive behaviour,
        // WifiManager.setWifiEnabled(), BluetoothAdapter.enable() and
        // background broadcasts without the Android 10+ restrictions.
        //noinspection ExpiredTargetSdkVersion
        targetSdk = 28
        versionCode = 20
        versionName = "1.9.9"
        vectorDrawables.useSupportLibrary = false
        resourceConfigurations += listOf("en")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key so the release APK installs straight away.
            // Replace with your own signingConfig for distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = false
    }
    lint {
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi", "ProtectedPermissions")
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        resources.excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "kotlin/**")
    }
    testOptions {
        // Robolectric needs the merged resources and manifest to start an Activity on the JVM
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation(gradleTestKit())   // test-only: runs the catalog guard in scratch Gradle projects
}

// Lets CatalogGuardTest find the real guard script and run scratch builds on the Gradle that is running the tests.
tasks.withType<Test>().configureEach {
    systemProperty("liquid.repoRoot", rootDir.absolutePath)
    systemProperty("liquid.gradleHome", gradle.gradleHomeDir?.absolutePath ?: "")
}
