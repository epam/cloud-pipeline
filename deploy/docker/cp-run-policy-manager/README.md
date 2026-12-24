# cp-run-policy-manager

Keeps a Calico `NetworkPolicy` (`crd.projectcalico.org/v1`) in the `default` namespace for each owner of the
pending and running `type=pipeline` pods, one per policy type: `common`, `internal` (the
`network_policy_type: internal` label) and `sensitive` (the `sensitive` label). It creates the policies from
`templates/`, patches them when a template or the owner's file shares change, and deletes them when the owner has
no such pods left. With `CP_RUN_POLICY_MANAGER_PERMISSIVE_ENABLED=true`, the members of the
`CP_RUN_POLICY_MANAGER_PERMISSIVE_ROLES` roles (`ROLE_ALLOW_ALL_POLICY` by default) get no `common` or `internal`
policy.

The group and version are the same in the Calico 3.14 the platform installs with Kubernetes 1.15 and in Calico
3.33 for Kubernetes 1.37, so one set of templates works on both.

## Kubernetes access

The manager reads the kubeconfig at `KUBECONFIG` or `~/.kube/config`. `cp-run-policy-manager-dpl.yaml` mounts
the node's `/root/.kube` there, so the pod gets the rights of that kubeconfig, which is usually `admin.conf`. The
file is read again for each request, so a renewed `admin.conf` copied to `/root/.kube/config` takes effect without
a restart. Only when no kubeconfig file exists, as in the aws-native `-awsn` deployment, does it use the pod's service
account; a kubeconfig that fails to load is an error, logged on each poll.

## Tests

```
python -m pip install -r requirements.txt pytest
python -m pytest tests
```

The CI's `run-policy-manager-tests` job (`.github/workflows/backend_tests.yml`) runs them, whenever this directory changes.
