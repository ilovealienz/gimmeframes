{
  description = "GimmeFrames — Paper plugin that hands you item frames";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs = { self, nixpkgs, flake-utils }:
    # Explicit list rather than eachDefaultSystem: nixpkgs 26.11 hard-errors on
    # evaluation for x86_64-darwin, which breaks `nix flake show --all-systems`.
    flake-utils.lib.eachSystem [
      "x86_64-linux"
      "aarch64-linux"
    ] (system:
      let
        pkgs = nixpkgs.legacyPackages.${system};

        # Paper 26.2 runs on Java 25, so build against the same JDK the server uses.
        jdk = pkgs.jdk25;
        maven = pkgs.maven.override { jdk_headless = jdk; };

        gimmeframes = maven.buildMavenPackage {
          pname = "gimmeframes";
          version = "1.0.0";
          src = ./.;

          # Nix fetches the Maven deps into a fixed-output derivation first.
          # Run a build once, take the hash Nix prints, and paste it here.
          # Note: this needs the paper-api version in pom.xml pinned to an exact
          # build (not the [26.2.build,) range) or the hash drifts every release.
          mvnHash = pkgs.lib.fakeHash;

          nativeBuildInputs = [ jdk ];

          installPhase = ''
            mkdir -p $out/share/gimmeframes
            install -Dm644 target/gimmeframes-*.jar $out/share/gimmeframes/GimmeFrames.jar
          '';

          meta = with pkgs.lib; {
            description = "/gimmeframes [amount] [glow] [player] for Paper 26.2";
            license = licenses.bsd0;
            platforms = platforms.unix;
          };
        };
      in
      {
        packages = {
          default = gimmeframes;
          inherit gimmeframes;
        };

        devShells.default = pkgs.mkShell {
          packages = [
            jdk
            maven
            pkgs.jdt-language-server
          ];

          env.JAVA_HOME = "${jdk}";

          shellHook = ''
            echo "gimmeframes dev shell — $(java -version 2>&1 | head -n1)"
            echo "  ./build.sh              build the jar"
            echo "  ./build.sh --install    build and copy it into a server's plugins/"
            echo "  ./build.sh --check      compile + tests"
          '';
        };

        formatter = pkgs.nixpkgs-fmt;
      });
}
