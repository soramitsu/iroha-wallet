# Shared settings for local Debug bridge builds. Sourced, not run.
#
# The bridge compiles in the public key allowed to install a KAGEMUSHA offline
# payment runtime. This wallet installs none, so local builds use the SHA-256 of
# "iroha-wallet local debug builds install no KAGEMUSHA runtime". Nobody holds a
# private key for it. A product release must set its own reviewed key.
export MOBILE_SDK_WALLET_RUNTIME_AUTHORITY="${MOBILE_SDK_WALLET_RUNTIME_AUTHORITY:-application-release-v1}"
export MOBILE_SDK_WALLET_RUNTIME_TRUST_ED25519_HEX="${MOBILE_SDK_WALLET_RUNTIME_TRUST_ED25519_HEX:-$(printf %s 'iroha-wallet local debug builds install no KAGEMUSHA runtime' | shasum -a 256 | cut -d' ' -f1)}"
export CARGO_BUILD_JOBS="${CARGO_BUILD_JOBS:-3}"
