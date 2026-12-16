#!/bin/bash

# Deletes prereg services in defined order
## Usage: ./delete-all.sh [kubeconfig]

if [ $# -ge 1 ] ; then
  KUBECONFIG=$(realpath -- "$1") || exit 1
  export KUBECONFIG
fi

function deleting_All() {
  ROOT_DIR=`pwd`

  declare -a module=("prereg-service"
                     "prereg-ui"
                     )

  echo Deleting prereg services

  for i in "${module[@]}"
  do
    cd $ROOT_DIR/"$i"
    ./delete.sh
  done

  echo Finished processing prereg delete scripts.
  return 0
}

# set commands for error handling.
set -e
set -o errexit   ## set -e : exit the script if any statement returns a non-true return value
set -o nounset   ## set -u : exit the script if you try to use an uninitialised variable
set -o errtrace  # trace ERR through 'time command' and other functions
set -o pipefail  # trace ERR through pipes
deleting_All   # calling function
