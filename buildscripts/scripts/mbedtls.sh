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

# Enable threading, since both ffmpeg and libcurl use mbedTLS
./scripts/config.py set MBEDTLS_THREADING_C
./scripts/config.py set MBEDTLS_THREADING_PTHREAD

opts=(
	# prevent linking with -lpthread, which does not exist on Android
	'THREADING=bionic'
	'CFLAGS=-fPIC'
)
make "${opts[@]}" -j$cores no_test
make "${opts[@]}" DESTDIR="$prefix_dir" install
