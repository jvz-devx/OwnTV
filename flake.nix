{
  description = "OwnTV build environment: JDK 25, the Android SDK and an Android TV emulator";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";

  outputs =
    { self, nixpkgs }:
    let
      systems = [
        "aarch64-darwin"
        "x86_64-linux"
      ];
      forAllSystems =
        f:
        nixpkgs.lib.genAttrs systems (
          system:
          f (
            import nixpkgs {
              inherit system;
              config = {
                # The Android SDK is unfree and can only be fetched after agreeing to Google's SDK
                # licence (https://developer.android.com/studio/terms).
                allowUnfree = true;
                android_sdk.accept_license = true;
              };
            }
          )
        );

      sdkFor =
        pkgs:
        (pkgs.androidenv.composeAndroidPackages {
          # Keep in step with compileSdk in app/build.gradle.kts and AGP's default build tools.
          platformVersions = [
            "36"
            "37.0"
          ];
          buildToolsVersions = [
            "36.0.0"
            "37.0.0"
          ];
          includeEmulator = true;
          includeSystemImages = true;
          systemImageTypes = [ "android-tv" ];
          abiVersions = [ (if pkgs.stdenv.hostPlatform.isAarch64 then "arm64-v8a" else "x86_64") ];
          includeNDK = false;
          includeCmake = false;
          includeSources = false;
        }).androidsdk;
    in
    {
      packages = forAllSystems (pkgs: rec {
        android-sdk = sdkFor pkgs;
        default = android-sdk;
      });

      devShells = forAllSystems (
        pkgs:
        let
          sdk = sdkFor pkgs;
        in
        {
          default = pkgs.mkShellNoCC {
            packages = [
              pkgs.jdk25
              pkgs.python3
              sdk
            ];
            JAVA_HOME = pkgs.jdk25.home;
            ANDROID_HOME = "${sdk}/libexec/android-sdk";
          };
        }
      );

      formatter = forAllSystems (pkgs: pkgs.nixfmt);
    };
}
