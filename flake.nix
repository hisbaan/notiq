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

      compilerArchive = pkgs.fetchurl {
        url = "https://github.com/anomalyco/blood/releases/download/v0.0.22/blood-0.0.22-linux-x86_64.tar.gz";
        hash = "sha256-8hiUUldZZ/ANdU6KnGfcapFfnY6BELZVFNz1JUfiC3s=";
      };
      bloodSource = pkgs.fetchFromGitHub {
        owner = "anomalyco";
        repo = "blood";
        rev = "0d07ddcf89721ce27cff19f8a346029fc0f28937";
        hash = "sha256-cKTClYp7lGg7g7yUDybvZFtJP488VRgGp9hx7z3NXhI=";
      };

      # Patching Blood's ELF interpreter changes its identity. Rebuild the matching
      # standard library once per compiler, independently of the desktop sources.
      compiler = pkgs.llvmPackages.stdenv.mkDerivation {
        name = "blood-0.0.22";
        src = bloodSource;
        nativeBuildInputs = with pkgs; [ patchelf llvmPackages.lld ];
        dontFixup = true;
        buildPhase = ''
          export HOME="$TMPDIR" BLOOD_CC="$NIX_CC/bin/clang"
          mkdir -p "$out/bin"
          tar xzf ${compilerArchive} -C "$out/bin" blood
          patchelf --set-interpreter "$(cat "$NIX_CC/nix-support/dynamic-linker")" "$out/bin/blood"
          "$out/bin/blood" build --std-store "$out/bin/std-store"
        '';
        dontInstall = true;
      };

      # Refresh this hash when desktop/package.lock changes.
      bloodDeps = pkgs.runCommand "notiq-blood-deps" {
        nativeBuildInputs = [ compiler pkgs.git ];
        GIT_SSL_CAINFO = "${pkgs.cacert}/etc/ssl/certs/ca-bundle.crt";
        outputHashMode = "recursive";
        outputHashAlgo = "sha256";
        outputHash = "sha256-JATljKSh1/k+rZxovwcQB/y8xyu/+yk+MgO1fjBgXJc=";
      } ''
        export HOME="$TMPDIR"
        cp -R ${./desktop} workspace
        chmod -R u+w workspace
        cd workspace
        blood pkg fetch
        cd "$HOME/.cache/blood/pkgs"
        mkdir "$out"
        cp -R .git-* .tag-* .ws-* [0-9a-f]* "$out/"
      '';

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
      packages.${system} = {
        default = self.packages.${system}.notiq;
        notiq = pkgs.llvmPackages.stdenv.mkDerivation {
          pname = "notiq";
          version = self.shortRev or "dev";
          src = ./desktop;
          nativeBuildInputs = with pkgs; [ compiler autoPatchelfHook makeWrapper llvmPackages.lld ];
          buildInputs = with pkgs; [ openssl gtk3 gtk-layer-shell at-spi2-core glib ];

          buildPhase = ''
            runHook preBuild
            export HOME="$TMPDIR"
            export BLOOD_CC="$NIX_CC/bin/clang"
            mkdir -p "$HOME/.cache/blood"
            cp -R ${bloodDeps} "$HOME/.cache/blood/pkgs"
            chmod -R u+w "$HOME/.cache/blood/pkgs"
            blood check
            blood build linux.main --release --frozen -o notiq
            runHook postBuild
          '';

          installPhase = ''
            runHook preInstall
            install -Dm755 notiq "$out/bin/notiq"
            wrapProgram "$out/bin/notiq" --prefix PATH : ${pkgs.lib.makeBinPath (with pkgs; [
              qrencode libnotify procps libsecret systemd
            ])}
            install -Dm644 linux/notiq.service "$out/lib/systemd/user/notiq.service"
            substituteInPlace "$out/lib/systemd/user/notiq.service" \
              --replace-fail %h/.local/bin/notiq "$out/bin/notiq"
            runHook postInstall
          '';
          doInstallCheck = true;
          installCheckPhase = "$out/bin/notiq --help";
          meta.mainProgram = "notiq";
        };
      };

      # Use the host Blood installation and keep Android SDK evaluation separate.
      devShells.${system} = {
        desktop = pkgs.mkShell {
          LIBRARY_PATH = pkgs.lib.makeLibraryPath (with pkgs; [ openssl gtk3 gtk-layer-shell at-spi2-core glib ]);
          LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath (with pkgs; [ openssl gtk3 gtk-layer-shell at-spi2-core glib ]);
          NOTIQ_ATSPI = "${pkgs.at-spi2-core}";
          packages = with pkgs; [
            qrencode libnotify procps libsecret openssl
          ];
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
