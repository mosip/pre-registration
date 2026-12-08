#!/bin/sh

# Runtime loader.path jars that are not Maven dependencies (country-pluggable SPIs).
# kernel-auth-adapter is a Maven dependency. TransliterationImpl lives in kernel-core.
set -e

echo "Downloading kernel ref-idobject validator into loader.path (not a Maven dependency)"
wget -q --show-progress "${kernel_ref_idobjectvalidator_url}" -O "${loader_path_env}"/kernel-ref-idobjectvalidator.jar
echo "Downloaded kernel ref-idobject validator"

echo "Downloading kernel virusscanner (ClamAV) into loader.path (not a Maven dependency)"
wget -q --show-progress "${virusscanner_url_env}" -O "${loader_path_env}"/kernel-virusscanner-clamav.jar
echo "Downloaded kernel virusscanner"
# The scanner jar bundles PDFBox 2 (via kernel-core). loader.path loads before BOOT-INF/lib,
# so it would shadow the service's PDFBox 3. The scanner does not use PDFBox (#1132).
# zip exits 12 when nothing matches (already-thin jar); that is fine.
zip -q -d "${loader_path_env}"/kernel-virusscanner-clamav.jar 'org/apache/pdfbox/*' 'org/apache/fontbox/*' || [ $? -eq 12 ]
echo "Removed bundled PDFBox from kernel virusscanner"

exec "$@"
