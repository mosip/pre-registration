# Pre-Registration Module
* To install the Pre-Registration module, follow the steps below.

## Install
```sh
./install.sh [kubeconfig]
  ```

## Uninstall
```sh
./delete.sh [kubeconfig]
```

## Restart
```sh
./restart.sh
```

#### NOTE: Pre-Registration UI is in this repo. Chart: `helm/prereg-ui`. Cluster scripts: `deploy/prereg-ui`. `./install.sh` also installs the UI.