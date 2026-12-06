#!/bin/bash -e

. ../../include/path.sh

if [ "$1" == "build" ]; then
	true
elif [ "$1" == "clean" ]; then
	make clean
	exit 0
else
	exit 255
fi

$0 clean # separate building not supported, always clean
if [[ "$ndk_triple" == "i686"* ]]; then
	./scripts/config.py unset MBEDTLS_AESNI_C
else
	./scripts/config.py set MBEDTLS_AESNI_C
fi

# since 3.6.6 mbedTLS defaults to /dev/random, which is known to block unnecessarily
./scripts/config.py set MBEDTLS_PLATFORM_DEV_RANDOM '"/dev/urandom"'

# FFmpeg calls psa_crypto_init() on every TLS connection and libcurl shares one
# RNG between connections, both from several threads. mbedTLS is only thread-safe
# with these enabled, otherwise concurrent first opens can crash.
./scripts/config.py set MBEDTLS_THREADING_C
./scripts/config.py set MBEDTLS_THREADING_PTHREAD

# THREADING=pthread (auto-detected from the above) would link the bundled
# programs with -lpthread, which does not exist on Android
make -j$cores THREADING=bionic no_test
make THREADING=bionic DESTDIR="$prefix_dir" install
