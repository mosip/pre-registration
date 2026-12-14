#!/bin/bash
# Uninstalls all prereg helm charts
## Usage: ./delete.sh [kubeconfig]

if [ $# -ge 1 ] ; then
  export KUBECONFIG=$1
fi

SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)

function deleting_prereg() {
  CONTEXT=$(kubectl config current-context)
  while true; do
      read -p "Are you sure you want to delete all prereg helm charts from kube context \"$CONTEXT\"?(y/N) " yn
      if [ "$yn" = "Y" ] || [ "$yn" = "y" ]
        then
          helm -n prereg delete prereg-service --ignore-not-found
          helm -n prereg delete prereg-application --ignore-not-found
          helm -n prereg delete prereg-batchjob
          helm -n prereg delete pridgenerator
          break
        else
          break
      fi
  done

  read -p "Do you want to delete prereg-ui?(Y/n) " ui_yn
  if [ "$ui_yn" = "Y" ] || [ "$ui_yn" = "y" ] || [ -z "$ui_yn" ]; then
    "$SCRIPT_DIR/../prereg-ui/delete.sh"
  elif [ "$ui_yn" = "N" ] || [ "$ui_yn" = "n" ]; then
    echo Skipping prereg-ui
  else
    echo "Unknown response"
    exit 1
  fi
  return 0
}

# set commands for error handling.
set -e
set -o errexit   ## set -e : exit the script if any statement returns a non-true return value
set -o nounset   ## set -u : exit the script if you try to use an uninitialised variable
set -o errtrace  # trace ERR through 'time command' and other functions
set -o pipefail  # trace ERR through pipes
deleting_prereg   # calling function
