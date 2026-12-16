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

`./install.sh` installs prereg-service, prereg-batchjob, and pridgenerator only. To install the UI as well (prereg-gateway, prereg-ui, rate-control EnvoyFilter), run `../prereg-ui/install.sh [kubeconfig]` with the same kubeconfig as the service install.

`./delete.sh` removes the service releases only and leaves the UI installed. To uninstall the UI (prereg-gateway, prereg-ui, rate-control EnvoyFilter), run `../prereg-ui/delete.sh [kubeconfig]` with the same kubeconfig.
