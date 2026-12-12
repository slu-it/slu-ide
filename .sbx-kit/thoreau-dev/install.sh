#!/usr/bin/env bash
# Installs what Thoreau's development needs on top of the default Claude Code sandbox: JDK 25 (the build's
# jvmToolchain(25) does not download one), the packages the scripts in .claude/scripts otherwise install on demand
# (virtual displays, window manager, screenshot and automation tools), and the programs some features and tests call.
# Runs as root, once per sandbox, as the kit's install hook (thoreau-dev.yaml). Safe to run again: installs only what
# is missing. Tested on Ubuntu 26.04 and on the default image docker.io/sbx/claude (Debian 13).
# Usage (by hand): sudo .sbx-kit/thoreau-dev/install.sh
set -euo pipefail

packages=(
  # JavaFX on a virtual display (setup-display.sh)
  xvfb libgtk-3-0t64 libx11-6 libxtst6 libxxf86vm1 libgl1 libasound2t64
  # The fonts JavaFX's default font resolves to on CI's Ubuntu; without them fontconfig falls back to Nimbus Sans,
  # whose other metrics fail UI tests that measure text (GitLogViewGraphUiTest, EbookPagePaintUiTest, EpubFileViewUiTest)
  fonts-dejavu-core
  # Screenshots, UI automation, display checks (xdpyinfo, xprop, xev)
  imagemagick xdotool x11-apps x11-utils
  # Window manager, so menus and dialogs get focus (run-app.sh)
  openbox
  # rsvg-convert for checking SVGs
  librsvg2-bin
  # Terminal tests with a real zsh
  zsh
  # Read Aloud (speech module)
  espeak-ng
  # Saved secrets on Linux (secrets module: secret-tool and a Secret Service)
  libsecret-tools gnome-keyring dbus
  # npm for the real-tsc tests (SLUIDE_TEST_TSC)
  nodejs npm
  # Building the newest git from source (install_git below); git itself to fetch the sources
  git build-essential libcurl4-openssl-dev libssl-dev zlib1g-dev libexpat1-dev gettext
)

if [ "$(id -u)" -ne 0 ]; then
  echo "install.sh must run as root" >&2
  exit 1
fi
export DEBIAN_FRONTEND=noninteractive

# A failing extra repository must not stop the install from the others.
update() { apt-get update -qq -o DPkg::Lock::Timeout=300 || echo "Warning: apt-get update reported errors; installing from what it could fetch" >&2; }
available() { [ -n "$(apt-cache policy "$1" 2>/dev/null | awk '/Candidate:/ && $2 != "(none)"')" ]; }
installed() { dpkg -s "$1" >/dev/null 2>&1; }
# The build's jvmToolchain(25) needs a JDK 25 (javac), whatever the default java is.
has_jdk25() {
  local javac
  for javac in /usr/lib/jvm/*/bin/javac; do
    [ -x "$javac" ] && "$javac" -version 2>&1 | grep -q '^javac 25' && return 0
  done
  return 1
}

# The agent kit's own startup hook may run apt-get at the same time; wait for it (at most 5 minutes) instead of
# failing on the lock or reading half-written lists.
for _ in $(seq 1 150); do pgrep -x apt-get >/dev/null 2>&1 || break; sleep 2; done
update
available bash || { echo "apt-get update fetched no package lists; check the network policy for the apt mirrors" >&2; exit 1; }

# Images older than Ubuntu 24.04 / Debian trixie have these libraries without the t64 suffix.
resolved=()
for package in "${packages[@]}"; do
  if [[ "$package" == *t64 ]] && ! installed "$package" && ! available "$package"; then
    package="${package%t64}"
  fi
  resolved+=("$package")
done

if available openjdk-25-jdk-headless; then
  resolved+=(openjdk-25-jdk-headless)
elif ! has_jdk25; then
  echo "JDK 25 is missing and openjdk-25-jdk-headless is not available from apt" >&2
  exit 1
fi

missing=()
for package in "${resolved[@]}"; do
  installed "$package" || missing+=("$package")
done

if [ "${#missing[@]}" -eq 0 ]; then
  echo "thoreau-dev: nothing to install"
else
  # With recommended packages, as in the sandbox this list was taken from (fonts, for one, come that way).
  apt-get install -y -qq -o DPkg::Lock::Timeout=300 "${missing[@]}"
  echo "thoreau-dev: installed ${missing[*]}"
fi

# The JDK's trust store. ca-certificates-java builds it from the per-certificate *.pem links in /etc/ssl/certs, which
# the default image does not have (only the bundle and the proxy CA's hash link), so it writes no store at all: the JDK
# then trusts nothing and Gradle cannot download. Built here from the same CA files instead, leaving /etc/ssl/certs as
# the sandbox set it up (its bundle carries the proxy CA between marker comments that update-ca-certificates drops).
# A store that exists gets the local CAs (the sandbox proxy's) added anyway: ca-certificates-java may have built it
# without them, from *.pem links only. Adding a CA the store has replaces it, so this is safe to run again.
install_java_cacerts() {
  local store=/etc/ssl/certs/java/cacerts jar=/usr/share/ca-certificates-java/ca-certificates-java.jar
  local storepass entries
  if [ ! -f "$jar" ] || ! command -v java >/dev/null; then
    echo "Warning: no ca-certificates-java or java; the JDK has no trust store and Gradle cannot download" >&2
    return 0
  fi
  # The password ca-certificates-java's own script uses, so its later runs can open the store.
  storepass=$(
    storepass=changeit
    if [ -f /etc/default/cacerts ]; then . /etc/default/cacerts; fi
    echo "$storepass"
  )
  entries=$(keytool -list -keystore "$store" -storepass "$storepass" 2>/dev/null | grep -c trustedCertEntry || true)
  # A store keytool cannot read (cut short while written) would make the tool fail; it is built anew.
  if [ -e "$store" ] && [ "$entries" -eq 0 ]; then
    rm -f "$store"
  fi
  # C.UTF-8 as in ca-certificates-java's own script, for the non-ASCII certificate file names.
  if {
    if [ "$entries" -eq 0 ]; then
      sed -n 's|^\([^#!].*\)$|/usr/share/ca-certificates/\1|p' /etc/ca-certificates.conf 2>/dev/null || true
    fi
    find /usr/local/share/ca-certificates -type f -name '*.crt' 2>/dev/null || true
  } | sed 's/^/+/' | LC_ALL='' LC_CTYPE=C.UTF-8 java -Xmx64m -jar "$jar" -storepass "$storepass" >/dev/null; then
    entries=$(keytool -list -keystore "$store" -storepass "$storepass" 2>/dev/null | grep -c trustedCertEntry || true)
  else
    entries=0
  fi
  if [ "$entries" -gt 1 ]; then
    echo "thoreau-dev: Java trust store $store holds $entries certificates"
  else
    echo "Warning: the Java trust store $store holds $entries certificates; Gradle cannot download" >&2
  fi
}
install_java_cacerts

# The newest git 2.x release, from the official repository, built into /usr/local (ahead of /usr/bin in PATH). Git 3.0
# will need Rust (cargo), so 2.x only; NO_RUST leaves out the optional Rust parts of 2.x. A failure keeps the
# distribution's git and only warns: the sandbox works with it, apart from tests that expect a newer git.
git_repository=https://github.com/git/git
install_git() {
  local latest current workdir
  latest=$(git ls-remote --tags --refs "$git_repository" 'v2.*' |
    sed -n 's|.*refs/tags/v\([0-9]*\.[0-9]*\.[0-9]*\)$|\1|p' | sort -V | tail -n 1 || true)
  if [ -z "$latest" ]; then
    echo "Warning: could not read git's releases from $git_repository; keeping $(git --version)" >&2
    return 0
  fi
  current=$(/usr/local/bin/git --version 2>/dev/null | awk '{print $3}' || true)
  if [ "$current" = "$latest" ]; then
    echo "thoreau-dev: git $latest is installed"
    return 0
  fi
  workdir=$(mktemp -d)
  local options=(prefix=/usr/local NO_TCLTK=1 NO_RUST=1)
  if git -c advice.detachedHead=false clone -q --depth 1 --branch "v$latest" "$git_repository" "$workdir/git" &&
    make -C "$workdir/git" -j "$(nproc)" "${options[@]}" all >"$workdir/build.log" 2>&1 &&
    make -C "$workdir/git" "${options[@]}" install >>"$workdir/build.log" 2>&1; then
    echo "thoreau-dev: installed $(/usr/local/bin/git --version)"
    rm -rf "$workdir"
  else
    echo "Warning: building git $latest failed (log: $workdir/build.log); keeping $(git --version)" >&2
  fi
}
install_git

# Rust for the real-app checks of Thoreau's Rust support and the opt-in rust-analyzer smoke test
# (docs/features/rust.md): rustup with the stable toolchain, rust-src (rust-analyzer's std sources), clippy and
# rustfmt, for the agent user in ~/.rustup and ~/.cargo, the layout Thoreau finds through the login shell as on a
# Mac. rustup-init comes from static.rust-lang.org with its published SHA-256. A failure only warns: the build and
# the tests need no Rust.
rust_user=agent
install_rustup() {
  local home arch init workdir
  home=$(getent passwd "$rust_user" | cut -d: -f6)
  if [ -z "$home" ]; then
    echo "Warning: no user $rust_user; Rust not installed" >&2
    return 0
  fi
  if [ -x "$home/.cargo/bin/rustup" ]; then
    echo "thoreau-dev: rustup is installed ($("$home/.cargo/bin/rustup" --version 2>/dev/null | head -n 1))"
    return 0
  fi
  case "$(uname -m)" in
    aarch64 | arm64) arch=aarch64 ;;
    x86_64 | amd64) arch=x86_64 ;;
    *)
      echo "Warning: no rustup for $(uname -m); Rust not installed" >&2
      return 0
      ;;
  esac
  workdir=$(mktemp -d)
  chmod 755 "$workdir"
  init="$workdir/rustup-init"
  local url="https://static.rust-lang.org/rustup/dist/$arch-unknown-linux-gnu/rustup-init"
  if curl -fsSL -o "$init" "$url" && curl -fsSL -o "$init.sha256" "$url.sha256" &&
    echo "$(awk '{print $1}' "$init.sha256")  $init" | sha256sum -c --quiet - &&
    chmod 755 "$init" &&
    runuser -u "$rust_user" -- env HOME="$home" USER="$rust_user" "$init" -y -q --profile minimal \
      --default-toolchain stable -c rust-src -c clippy -c rustfmt >"$workdir/rustup.log" 2>&1; then
    # rustup adds this line to the files it knows; make sure zsh (.zshenv), login shells and bash all have it.
    local file
    for file in .zshenv .profile .bashrc; do
      runuser -u "$rust_user" -- touch "$home/$file"
      grep -qF '.cargo/env' "$home/$file" || echo '. "$HOME/.cargo/env"' >>"$home/$file"
    done
    local cargo_version
    cargo_version=$(runuser -u "$rust_user" -- env HOME="$home" "$home/.cargo/bin/cargo" --version)
    echo "thoreau-dev: installed $("$home/.cargo/bin/rustup" --version 2>/dev/null | head -n 1) with $cargo_version"
    rm -rf "$workdir"
  else
    echo "Warning: installing rustup failed (log: $workdir/rustup.log); Rust is missing" >&2
  fi
}
install_rustup
