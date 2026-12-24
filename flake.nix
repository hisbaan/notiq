{
  description = "Notiq: notification actions (one-time codes first)";

  inputs = {
    nixpkgs.url = "github:nixos/nixpkgs/nixos-unstable";
  };

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = {
          allowUnfree = true;
          android_sdk.accept_license = true;
        };
      };

      # Keep in sync with app/build.gradle.kts (compileSdk, buildToolsVersion).
      buildToolsVersion = "37.0.0";
      androidComposition = pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37.0" ];
        buildToolsVersions = [ buildToolsVersion ];
        includeEmulator = false;
        includeSystemImages = false;
        includeNDK = false;
      };
      androidSdk = androidComposition.androidsdk;
      sdkRoot = "${androidSdk}/libexec/android-sdk";
    in {
      # Blood 0.0.22 comes from the host. Keep Android SDK evaluation separate.
      devShells.${system} = {
        desktop = pkgs.mkShell {
          LIBRARY_PATH = pkgs.lib.makeLibraryPath (with pkgs; [ openssl gtk3 gtk-layer-shell at-spi2-core glib ]);
          LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath (with pkgs; [ openssl gtk3 gtk-layer-shell at-spi2-core glib ]);
          NOTIQ_ATSPI = "${pkgs.at-spi2-core}";
          packages = with pkgs; [
            qrencode libnotify procps libsecret caddy openssl
          ];
        };
        relay = pkgs.mkShell {
          packages = [ pkgs.caddy ];
        };

        default = pkgs.mkShell {
          packages = [
            androidSdk
            pkgs.jdk17
            pkgs.gradle
          ];

          ANDROID_HOME = sdkRoot;
          ANDROID_SDK_ROOT = sdkRoot;
          JAVA_HOME = pkgs.jdk17.home;
          # AGP downloads a dynamically linked aapt2 from Maven; use the SDK's patched one.
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdkRoot}/build-tools/${buildToolsVersion}/aapt2";
        };
      };
    };
}
