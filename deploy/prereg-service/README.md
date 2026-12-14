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

#### NOTE: Pre-Registration UI is in this repo. Chart: `helm/prereg-ui`. Cluster scripts: `deploy/prereg-ui`.

`./install.sh` and `./delete.sh` ask `Do you want to install/delete prereg-ui?(Y/n)` and, if you accept, call `deploy/prereg-ui/install.sh` or `deploy/prereg-ui/delete.sh`. Enter, `y` or `Y` proceeds; `n` or `N` skips; any other answer prints `Unknown response` and exits.

To install the UI on its own (prereg-gateway, prereg-ui, rate-control EnvoyFilter):

```sh
../prereg-ui/install.sh [kubeconfig]
```