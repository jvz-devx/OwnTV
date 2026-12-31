plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "tv.own.owntv.baselineprofile"
    compileSdk {
        version = release(37)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // Same reason as :app — androidx.benchmark's prebuilt .so are already stripped, so the strip
        // step only ever printed "Unable to strip …" without changing a byte.
        jniLibs {
            keepDebugSymbols += "**/*.so"
        }
    }

    defaultConfig {
        // Macrobenchmark needs API 28+ to read the compilation state it drives.
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The recording runs on whatever emulator there is: -Powntv.recordAbi=standard on an ARM one.
        missingDimensionStrategy("abi", providers.gradleProperty("owntv.recordAbi").getOrElse("x86_64"))
    }

    // :app is multi-flavor (abi), and an emulator only installs the flavor of its own processor. Which one
    // this module drives follows owntv.recordAbi above; without it that is x86_64.
    // The list holds names of code paths, not machine code, so one recording serves every ABI.
    targetProjectPath = ":app"
}

// Run on a single connected device/emulator. Set `useConnectedDevices = false` and add a managed
// device here if this ever needs to run unattended in CI.
baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.junit)
    implementation(libs.androidx.espresso.core)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
