#!/bin/sh

# Runtime loader.path jars that are not Maven dependencies (country-pluggable SPIs).
# kernel-auth-adapter is a Maven dependency. TransliterationImpl lives in kernel-core.
set -e

# zip: strip PDFBox 2 from the virus-scanner jar (loader.path shadows PDFBox 3).
# su-exec: drop to mosip after apk (entrypoint is root).
apk add --no-cache zip su-exec

echo "Downloading kernel ref-idobject validator into loader.path (not a Maven dependency)"
wget -q --show-progress "${kernel_ref_idobjectvalidator_url}" -O "${loader_path_env}"/kernel-ref-idobjectvalidator.jar
echo "Downloaded kernel ref-idobject validator"

echo "Downloading kernel virusscanner (ClamAV) into loader.path (not a Maven dependency)"
wget -q --show-progress "${virusscanner_url_env}" -O "${loader_path_env}"/kernel-virusscanner-clamav.jar
echo "Downloaded kernel virusscanner"

# loader.path is searched before BOOT-INF/lib. PDFBox 2 inside the ClamAV SPI
# shadows PDFBox 3 Loader.loadPDF. ClamAV itself does not need those classes.
zip -d "${loader_path_env}/kernel-virusscanner-clamav.jar" \
	'org/apache/pdfbox/*' 'org/apache/fontbox/*' >/dev/null 2>&1 || true
echo "Stripped bundled PDFBox from kernel-virusscanner-clamav.jar"

chown -R "${container_user_uid}:${container_user_gid}" "${loader_path_env}"

exec su-exec "${container_user_uid}:${container_user_gid}" "$@"
